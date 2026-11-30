#!/usr/bin/env python3
"""Exercise customer profiles and eligibility using real Keycloak tokens and PostgreSQL."""
import uuid
from smoke import ENV, GATEWAY, SERVICE_URLS, request
from dev_auth import user, grant, CUSTOMER_SCOPES


def main():
    customer = user('demo', 'DEMO_USER_PASSWORD', CUSTOMER_SCOPES)
    blocked = user('demo-blocked', 'DEMO_BLOCKED_CUSTOMER_PASSWORD', CUSTOMER_SCOPES)
    operator = user('operator', 'DEMO_OPERATOR_PASSWORD', 'customers:read customers:manage')
    read_only = user('operator', 'DEMO_OPERATOR_PASSWORD', 'customers:read')
    mine = request(GATEWAY + '/api/v1/customers/me', token=customer)
    assert mine['id'] == request(GATEWAY + '/api/v1/me', token=customer)['customerId']
    changed = request(GATEWAY + '/api/v1/customers/me', 'PATCH', {'phone': mine['phone'], 'version': mine['version']}, customer)
    assert changed['id'] == mine['id'] and changed['customerNumber'] == mine['customerNumber']
    request(GATEWAY + '/api/v1/customers/me', 'PATCH', {'firstName': 'Spoof', 'customerId': str(uuid.uuid4()), 'version': changed['version']}, customer, 400)
    request(GATEWAY + '/api/v1/customers/' + mine['id'], token=customer, expected=403)
    assert request(GATEWAY + '/api/v1/customers/' + mine['id'], token=operator)['id'] == mine['id']
    request(GATEWAY + '/api/v1/customers/' + mine['id'] + '/status', 'PATCH', {'status': 'BLOCKED', 'reason': 'Not permitted', 'version': changed['version']}, read_only, 403)
    request(GATEWAY + '/api/v1/customers/' + str(uuid.uuid4()), token=operator, expected=403)
    profile = request(GATEWAY + '/api/v1/customers/me', token=blocked)
    assert profile['status'] == 'BLOCKED'
    request(GATEWAY + '/api/v1/customers/me', 'PATCH', {'firstName': 'No', 'version': profile['version']}, blocked, 403)
    failure = request(GATEWAY + '/api/v1/accounts', token=blocked, expected=403)
    assert failure['code'] == 'CUSTOMER_BLOCKED', failure
    service = grant({'grant_type': 'client_credentials', 'client_id': 'account-service', 'scope': 'internal:customers:eligibility'}, ENV['ACCOUNT_SERVICE_CLIENT_SECRET'])
    url = SERVICE_URLS['customer'] + '/internal/v1/customers/'
    assert request(url + mine['id'] + '/eligibility', token=service)['eligible'] is True
    decision = request(url + profile['id'] + '/eligibility', token=service)
    assert decision['eligible'] is False and decision['reason'] == 'CUSTOMER_BLOCKED'
    request(url + mine['id'] + '/eligibility', token=customer, expected=403)
    missing = request(url + str(uuid.uuid4()) + '/eligibility', token=service, expected=404)
    assert missing['code'] == 'CUSTOMER_NOT_FOUND'
    print('PASS customer self-service, canonical identity, scoped operator access, blocking, error propagation and internal eligibility')


if __name__ == '__main__':
    main()
