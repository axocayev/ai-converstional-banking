#!/usr/bin/env python3
"""Apply the development realm configuration without replacing existing user subjects.

Uses Keycloak's admin API, never edits an identity database or logs credentials.
Not a production realm migration tool.
"""
import json
import os
from pathlib import Path
import re
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]


def main():
    env = {}
    if (ROOT / '.env').exists():
        for line in (ROOT / '.env').read_text().splitlines():
            if line.strip() and not line.startswith('#'):
                key, value = line.split('=', 1)
                env[key] = value
    env.update(os.environ)
    source = (ROOT / 'infra/docker/keycloak/dev/minibank-realm.json').read_text()
    # Substitute inside the parsed representation to preserve JSON escaping for any secret value.
    def expand(value):
        if isinstance(value, dict):
            return {key: expand(item) for key, item in value.items()}
        if isinstance(value, list):
            return [expand(item) for item in value]
        if isinstance(value, str) and re.fullmatch(r'\$\{[A-Z_]+}', value):
            name = value[2:-1]
            if not env.get(name) or env[name] == 'CHANGE_ME':
                raise SystemExit(f'Configure {name} in private .env first')
            return env[name]
        return value
    realm = expand(json.loads(source))
    base = env.get('KEYCLOAK_URL', 'http://localhost:8180')
    data = urllib.parse.urlencode({'grant_type': 'password', 'client_id': 'admin-cli',
                                  'username': env['KEYCLOAK_ADMIN'], 'password': env['KEYCLOAK_ADMIN_PASSWORD']}).encode()
    req = urllib.request.Request(base + '/realms/master/protocol/openid-connect/token', data=data)
    try:
        with urllib.request.urlopen(req, timeout=15) as response:
            token = json.load(response)['access_token']
    except urllib.error.HTTPError as ex:
        raise SystemExit(f'Keycloak administration authentication failed (HTTP {ex.code}); check local configuration')

    def api(path, method='GET', body=None, optional=False):
        req = urllib.request.Request(base + '/admin/' + path, method=method,
                                     data=None if body is None else json.dumps(body).encode(),
                                     headers={'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'})
        try:
            with urllib.request.urlopen(req, timeout=15) as response:
                result = response.read()
                return json.loads(result) if result else None
        except urllib.error.HTTPError as ex:
            if optional and ex.code == 404:
                return None
            raise SystemExit(f'Keycloak configuration failed: {method} {path} (HTTP {ex.code})')
    def sync_mappers(owner, desired):
        existing = {mapper['name']: mapper['id'] for mapper in api(owner + '/protocol-mappers/models')}
        for mapper in desired:
            if mapper['name'] in existing:
                ident = existing[mapper['name']]
                api(owner + '/protocol-mappers/models/' + ident, 'PUT', dict(mapper, id=ident))
            else:
                api(owner + '/protocol-mappers/models', 'POST', mapper)
    path = 'realms/minibank'
    if api(path, optional=True) is None:
        api('realms', 'POST', realm)
        print('Created development realm minibank.')
    else:
        api(path, 'PUT', {key: realm[key] for key in ['enabled', 'registrationAllowed', 'resetPasswordAllowed', 'sslRequired', 'accessTokenLifespan', 'ssoSessionIdleTimeout']})
    clients = {}
    for client in realm['clients']:
        existing = api(path + '/clients?' + urllib.parse.urlencode({'clientId': client['clientId']}))
        # Assign client scopes only after they have been provisioned below.
        body = {key: value for key, value in client.items() if key not in ['defaultClientScopes', 'optionalClientScopes', 'protocolMappers']}
        if existing:
            client_id = existing[0]['id']
            api(path + '/clients/' + client_id, 'PUT', body)
        else:
            api(path + '/clients', 'POST', body)
            client_id = api(path + '/clients?' + urllib.parse.urlencode({'clientId': client['clientId']}))[0]['id']
        clients[client['clientId']] = client_id
        sync_mappers(path + '/clients/' + client_id, client.get('protocolMappers', []))
    for client_name, roles in realm['roles']['client'].items():
        endpoint = path + '/clients/' + clients[client_name] + '/roles'
        known = {role['name'] for role in api(endpoint)}
        for role in roles:
            if role['name'] not in known:
                api(endpoint, 'POST', role)
    for role in realm['roles']['realm']:
        endpoint = path + '/roles/' + urllib.parse.quote(role['name'], safe='')
        if api(endpoint, optional=True) is None:
            api(path + '/roles', 'POST', {'name': role['name']})
        composite = role.get('composites', {}).get('client', {}).get('minibank-api', [])
        assigned = api(endpoint + '/composites')
        extras = [item for item in assigned if not (item.get('clientRole') and item.get('name') in composite and item.get('containerId') == clients['minibank-api'])]
        if extras:
            api(endpoint + '/composites', 'DELETE', extras)
        if composite:
            values = [api(path + '/clients/' + clients['minibank-api'] + '/roles/' + urllib.parse.quote(name, safe='')) for name in composite]
            api(endpoint + '/composites', 'POST', values)
    scopes = {scope['name']: scope['id'] for scope in api(path + '/client-scopes')}
    for scope in realm['clientScopes']:
        if scope['name'] in scopes:
            api(path + '/client-scopes/' + scopes[scope['name']], 'PUT', {key: value for key, value in scope.items() if key != 'protocolMappers'})
        else:
            api(path + '/client-scopes', 'POST', scope)
    scopes = {scope['name']: scope['id'] for scope in api(path + '/client-scopes')}
    for scope in realm['clientScopes']:
        sync_mappers(path + '/client-scopes/' + scopes[scope['name']], scope.get('protocolMappers', []))
    for client in realm['clients']:
        client_path = path + '/clients/' + clients[client['clientId']]
        for kind in ['default', 'optional']:
            desired = set(client.get(kind + 'ClientScopes', []))
            existing = api(client_path + '/' + kind + '-client-scopes')
            for scope in existing:
                if scope['name'] not in desired:
                    api(client_path + '/' + kind + '-client-scopes/' + scope['id'], 'DELETE')
            for name in desired:
                api(client_path + '/' + kind + '-client-scopes/' + scopes[name], 'PUT')
    for mapping in realm['scopeMappings']:
        endpoint = (path + '/client-scopes/' + scopes[mapping['clientScope']] if 'clientScope' in mapping
                    else path + '/clients/' + clients[mapping['client']]) + '/scope-mappings/realm'
        api(endpoint, 'POST', [api(path + '/roles/' + role) for role in mapping['roles']])
    for user in realm['users']:
        if 'serviceAccountClientId' in user:
            actual = api(path + '/clients/' + clients[user['serviceAccountClientId']] + '/service-account-user')
        else:
            existing = api(path + '/users?' + urllib.parse.urlencode({'username': user['username'], 'exact': 'true'}))
            if existing:
                actual = existing[0]
            else:
                api(path + '/users', 'POST', {key: value for key, value in user.items() if key != 'realmRoles'})
                actual = api(path + '/users?' + urllib.parse.urlencode({'username': user['username'], 'exact': 'true'}))[0]
        mappings = path + '/users/' + actual['id'] + '/role-mappings/realm'
        excess = [role for role in api(mappings) if role['name'] in {'CUSTOMER', 'BANK_OPERATOR', 'ADMIN', 'SERVICE'} and role['name'] not in user['realmRoles']]
        if excess:
            api(mappings, 'DELETE', excess)
        api(mappings, 'POST',
            [api(path + '/roles/' + role) for role in user['realmRoles']])
        for client_name, role_names in user.get('clientRoles', {}).items():
            existing_clients = api(path + '/clients?' + urllib.parse.urlencode({'clientId': client_name}))
            if not existing_clients:
                raise SystemExit('Required Keycloak client missing: ' + client_name)
            target = existing_clients[0]['id']
            role_values = [api(path + '/clients/' + target + '/roles/' + urllib.parse.quote(role, safe='')) for role in role_names]
            api(path + '/users/' + actual['id'] + '/role-mappings/clients/' + target, 'POST', role_values)
    print('Updated development roles, scopes and clients; preserved existing user IDs and passwords.')


if __name__ == '__main__':
    main()
