#!/usr/bin/env python3
"""Real-Keycloak authorization checks against the development Compose stack.

Run after smoke.py. All access tokens are issued by Keycloak; this script never signs one.
"""
import base64
import json
import urllib.parse
import urllib.request
import uuid
from smoke import ENV, GATEWAY, KEYCLOAK, SERVICE_URLS, request

from dev_auth import CUSTOMER_SCOPES, grant, user


def main():
    customer = user('demo', 'DEMO_USER_PASSWORD', CUSTOMER_SCOPES)
    other = user('demo-other', 'DEMO_OTHER_CUSTOMER_PASSWORD', CUSTOMER_SCOPES)
    operator = user('operator', 'DEMO_OPERATOR_PASSWORD', 'applications:review loans:approve customers:read')
    review_only = user('operator', 'DEMO_OPERATOR_PASSWORD', 'applications:review customers:read')
    admin = user('demo-admin', 'DEMO_ADMIN_PASSWORD', 'products:manage users:manage')
    mine = request(GATEWAY + '/api/v1/me', token=customer)
    theirs = request(GATEWAY + '/api/v1/me', token=other)
    assert mine['customerId'] != theirs['customerId']
    assert request(GATEWAY + '/api/v1/me', token=customer)['customerId'] == mine['customerId']
    for token, role in [(customer, 'CUSTOMER'), (operator, 'BANK_OPERATOR'), (admin, 'ADMIN')]:
        assert role in request(GATEWAY + '/api/v1/me', token=token)['roles']
    print('PASS Keycloak roles, current user and stable customer identity mapping')

    endpoint = GATEWAY + '/api/v1/accounts'
    request(endpoint, expected=401)
    request(endpoint, token='not-a-jwt', expected=401)
    parts = customer.split('.')
    parts[2] = ('A' if parts[2][0] != 'A' else 'B') + parts[2][1:]
    request(endpoint, token='.'.join(parts), expected=401)
    account = request(endpoint, 'POST', {'currency': 'AZN'}, customer, 201)
    foreign = request(endpoint, 'POST', {'currency': 'AZN'}, other, 201)
    request(endpoint + '/' + account['id'], token=other, expected=404)
    request(endpoint + '?customerId=' + mine['customerId'], token=other, expected=400)
    request(endpoint, 'POST', {'currency': 'AZN', 'customerId': mine['customerId']}, other, 400)
    request(endpoint, token=operator, expected=403)
    request(endpoint, token=admin, expected=403)
    request(GATEWAY + '/api/v1/cards/orders', 'POST', {'accountId': foreign['id'], 'productId': '50000000-0000-4000-8000-000000000001'}, customer, 404, {'Idempotency-Key': 'auth-card:' + str(uuid.uuid4())})
    request(GATEWAY + '/api/v1/transfers', 'POST', {'sourceAccountId': foreign['id'], 'destinationAccountId': account['id'],
            'amount': '1.00', 'currency': 'AZN'}, customer, 404, {'Idempotency-Key': 'auth-transfer:' + str(uuid.uuid4())})
    print('PASS 401 versus 403, signature rejection, and customer/account horizontal escalation defenses')

    loan = request(GATEWAY + '/api/v1/loans/applications', 'POST', {'productId': '70000000-0000-4000-8000-000000000001', 'disbursementAccountId': account['id'], 'amount': '100.00', 'termMonths': 6}, customer, 201, {'Idempotency-Key': 'auth-loan:' + str(uuid.uuid4())})
    review = GATEWAY + '/api/v1/loans/applications/review'
    request(review, token=customer, expected=403)
    request(review, token=admin, expected=403)
    assert any(entry['id'] == loan['id'] for entry in request(review, token=operator)['items'])
    approval = GATEWAY + '/api/v1/loans/applications/' + loan['id'] + '/approve'
    request(approval, 'POST', {}, customer, 403)
    request(approval, 'POST', {}, review_only, 403)
    assert request(approval, 'POST', {}, operator)['status'] == 'DISBURSED'
    assert request(approval, 'POST', {}, operator)['status'] == 'DISBURSED'
    print('PASS operator role, review/approval scope separation and approval state transition')

    ownership_token = grant({'grant_type': 'client_credentials', 'client_id': 'card-service',
                             'scope': 'internal:accounts:ownership'}, ENV['CARD_SERVICE_CLIENT_SECRET'])
    identity_token = grant({'grant_type': 'client_credentials', 'client_id': 'card-service',
                            'scope': 'internal:customers:resolve'}, ENV['CARD_SERVICE_CLIENT_SECRET'])
    ownership = SERVICE_URLS['account'] + '/internal/v1/accounts/' + account['id'] + '/ownership'
    # The ownership endpoint returns no content, unlike the JSON helper.
    def ownership_status(user_token, expected):
        req = urllib.request.Request(ownership, headers={'Authorization': 'Bearer ' + ownership_token, 'X-Customer-Authorization': 'Bearer ' + user_token})
        try:
            with urllib.request.urlopen(req, timeout=15) as response:
                assert response.status == expected
        except urllib.error.HTTPError as error:
            assert error.code == expected
    ownership_status(customer, 204)
    ownership_status(other, 404)
    request(SERVICE_URLS['account'] + '/api/v1/accounts', token=ownership_token, expected=403)
    request(endpoint, token=ownership_token, expected=401)  # Internal audience is never accepted by the edge.
    request(SERVICE_URLS['account'] + '/internal/v1/accounts/' + account['id'] + '/ownership' + mine['customerId'], token=customer, expected=403)
    internal = SERVICE_URLS['customer'] + '/internal/v1/customer-identities/resolve?subject=' + urllib.parse.quote(mine['subject'], safe='')
    assert request(internal, token=identity_token)['customerId'] == mine['customerId']
    request(internal, token=ownership_token, expected=401)  # Wrong target audience.
    request(internal, token=customer, expected=403)
    print('PASS client credentials, target audience isolation, scopes and internal account ownership')
    print('JWT expiry and missing-expiry rejection are additionally covered by offline cryptographic Java tests.')


if __name__ == '__main__':
    main()
