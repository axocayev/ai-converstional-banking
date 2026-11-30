"""Keycloak-issued development tokens for smoke/sample scripts; no token signing or persistence."""
import base64
import json
import urllib.parse
import urllib.request
from smoke import ENV, KEYCLOAK

CUSTOMER_SCOPES = 'knowledge:read accounts:read accounts:open transfers:create cards:order loans:apply deposits:open'


def grant(fields, client_secret=None):
    headers = {'Content-Type': 'application/x-www-form-urlencoded'}
    if client_secret:
        encoded = base64.b64encode((fields['client_id'] + ':' + client_secret).encode()).decode()
        headers['Authorization'] = 'Basic ' + encoded
    req = urllib.request.Request(KEYCLOAK + '/realms/minibank/protocol/openid-connect/token',
                                 data=urllib.parse.urlencode(fields).encode(), headers=headers)
    with urllib.request.urlopen(req, timeout=15) as response:
        return json.load(response)['access_token']


def user(username, password_key, scopes):
    return grant({'grant_type': 'password', 'client_id': 'minibank-smoke', 'username': username,
                  'password': ENV[password_key], 'scope': 'openid ' + scopes})
