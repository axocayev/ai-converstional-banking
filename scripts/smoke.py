#!/usr/bin/env python3
"""Exercise the running Compose stack using only Python's standard library."""
import json
from decimal import Decimal
import os
from pathlib import Path
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
ENV = {}
if (ROOT / '.env').exists():
    for line in (ROOT / '.env').read_text().splitlines():
        if line.strip() and not line.startswith('#'):
            key, value = line.split('=', 1)
            ENV[key] = value
ENV.update(os.environ)
GATEWAY = ENV.get('GATEWAY_URL', 'http://localhost:8080')
KEYCLOAK = ENV.get('KEYCLOAK_URL', 'http://localhost:8180')
SERVICE_URLS = {name: ENV.get(name.upper() + "_SERVICE_URL", f"http://localhost:{ENV.get(name.upper() + '_PORT', str(8081 + index))}")
                for index, name in enumerate(['customer', 'account', 'card', 'transfer', 'loan', 'deposit'])}
CORRELATION = 'smoke-' + str(uuid.uuid4())


def request(url, method='GET', body=None, token=None, expected=200, extra_headers=None):
    headers = {'X-Correlation-ID': CORRELATION}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    headers.update(extra_headers or {})
    data = None
    if body is not None:
        headers['Content-Type'] = 'application/json'
        data = json.dumps(body).encode()
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        response = urllib.request.urlopen(req, timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        assert response.status in ((expected,) if isinstance(expected, int) else expected), f'{method} {url}: expected {expected}, got {response.status}'
        if '/api/' in url:
            assert response.headers.get('X-Correlation-ID') == CORRELATION, 'Correlation ID was not preserved'
        return json.load(response)


def main():
    password = ENV.get('DEMO_USER_PASSWORD')
    if not password:
        raise SystemExit('Set DEMO_USER_PASSWORD or generate .env with scripts/init-env.py')
    deadline = time.monotonic() + 300
    for name, base in {'gateway': GATEWAY, **SERVICE_URLS}.items():
        while True:
            try:
                assert request(base + '/actuator/health')['status'] == 'UP'
                break
            except (OSError, AssertionError):
                if time.monotonic() >= deadline:
                    raise SystemExit(f'{name} did not become healthy within 300 seconds')
                time.sleep(2)
    form = urllib.parse.urlencode({'grant_type': 'password', 'client_id': 'minibank-smoke',
                                  'username': 'demo', 'password': password, 'scope': 'openid accounts:read accounts:open transfers:create cards:order loans:apply deposits:open'}).encode()
    req = urllib.request.Request(KEYCLOAK + '/realms/minibank/protocol/openid-connect/token', data=form)
    with urllib.request.urlopen(req, timeout=15) as response:
        token = json.load(response)['access_token']
    examples = json.loads((ROOT / 'docs/api-examples.json').read_text())
    account_ids = []
    for resource in ['customers', 'accounts', 'cards', 'transfers', 'loans', 'deposits']:
        endpoint = f'{GATEWAY}/api/v1/{resource}' + ('/orders' if resource == 'cards' else '/applications' if resource in ('loans', 'deposits') else '')
        denied = request(endpoint, expected=401)
        assert denied['code'] == 'UNAUTHORIZED'
        invalid = request(endpoint, 'POST', {}, token, 400,
                          {'Idempotency-Key': 'smoke-invalid-deposit'} if resource == 'deposits' else None)
        assert invalid['code'] == 'VALIDATION_FAILED' and invalid['fieldErrors']
        body = examples[resource[:-1]].copy()
        if resource == 'loans':
            body['disbursementAccountId'] = account_ids[0]
        if resource == 'cards':
            body['accountId'] = account_ids[0]
        if resource == 'transfers':
            funded = [a for a in request(GATEWAY + '/api/v1/accounts', token=token) if Decimal(a['balance']) >= Decimal(body['amount'])]
            assert funded, 'Run scripts/seed-dev-accounts.py before the transfer smoke check'
            body['sourceAccountId'], body['destinationAccountId'] = funded[0]['id'], account_ids[1]
        if resource == 'deposits':
            funded = [a for a in request(GATEWAY + '/api/v1/accounts', token=token) if Decimal(a['balance']) >= Decimal(body['amount'])]
            assert funded, 'Run scripts/seed-dev-accounts.py before the deposit smoke check'
            body['sourceAccountId'] = funded[0]['id']
        if resource == 'customers':
            current = request(endpoint + '/me', token=token, expected=(200, 404))
            created = current if 'id' in current else request(endpoint, 'POST', body, token, 201)
        else:
            created = request(endpoint, 'POST', body, token, (201, 202) if resource in ('transfers', 'deposits') else 201, {'Idempotency-Key': 'smoke-' + resource + ':' + str(uuid.uuid4())} if resource in ('cards', 'transfers', 'loans', 'deposits') else None)
        if resource == 'transfers':
            posting_deadline = time.monotonic() + 90
            while created['status'] == 'PENDING' and time.monotonic() < posting_deadline:
                time.sleep(1)
                created = request(endpoint, 'POST', body, token, (201, 202), {'Idempotency-Key': created['idempotencyKey']})
            assert created['status'] == 'COMPLETED', 'Transfer remained pending; inspect account connectivity and authorization'
        uuid.UUID(created['id'])
        stored = request(endpoint + ('/me' if resource == 'customers' else '/' + created['id']), token=token)
        assert stored['id'] == created['id']
        listed = request(endpoint, token=token)
        if resource == 'loans': listed = listed['items']
        assert any(row['id'] == created['id'] for row in listed)
        if resource != 'customers':
            missing = request(endpoint + '/' + str(uuid.uuid4()), token=token, expected=404)
            assert missing['status'] == 404
        if resource == 'accounts':
            account_ids.append(created['id'])
            account_ids.append(request(endpoint, 'POST', body, token, 201)['id'])
        print(f'PASS {resource}: authenticated routing, validation, persistence, correlation, missing resource')
    with urllib.request.urlopen(ENV.get('FRONTEND_URL', 'http://localhost:3000'), timeout=10) as response:
        assert response.status == 200 and b'<div id="root">' in response.read()
    print('PASS frontend and all seven backend health endpoints')


if __name__ == '__main__':
    main()
