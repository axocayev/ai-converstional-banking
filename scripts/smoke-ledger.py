#!/usr/bin/env python3
"""Real-Keycloak/PostgreSQL checks for scoped posting and customer account history.

Run seed-dev-customers.py and seed-dev-accounts.py first. Values remain Decimal strings.
"""
from decimal import Decimal
import uuid
from smoke import ENV, GATEWAY, SERVICE_URLS, request
from dev_auth import user, grant, CUSTOMER_SCOPES


def main():
    alice = user('demo', 'DEMO_USER_PASSWORD', CUSTOMER_SCOPES)
    bob = user('demo-other', 'DEMO_OTHER_CUSTOMER_PASSWORD', CUSTOMER_SCOPES)
    def oldest(token):
        return min(request(GATEWAY + '/api/v1/accounts', token=token), key=lambda a: (a['createdAt'], a['id']))
    source, destination = oldest(alice), oldest(bob)
    before = Decimal(source['balance'])
    initial_total = before + Decimal(destination['balance'])
    transfer_token = grant({'grant_type': 'client_credentials', 'client_id': 'transfer-service',
                            'scope': 'internal:accounts:transfers:post internal:accounts:operations:read'}, ENV['TRANSFER_SERVICE_CLIENT_SECRET'])
    base = SERVICE_URLS['account'] + '/internal/v1/account-operations'
    def post_transfer(amount, body=None, key=None, proof=alice, expected=200):
        body = body or {'operationId': str(uuid.uuid4()), 'transferId': str(uuid.uuid4()), 'sourceAccountId': source['id'],
                        'destinationAccountId': destination['id'], 'amount': amount, 'currency': 'AZN', 'description': 'Demo transfer booking'}
        key = key or 'smoke-ledger:' + body['operationId']
        result = request(base + '/transfers', 'POST', body, transfer_token, expected,
                         {'Idempotency-Key': key, 'X-Customer-Authorization': 'Bearer ' + proof})
        return result, body, key
    result, body, key = post_transfer('1.23')
    replay, _, _ = post_transfer('1.23', body, key)
    assert result == replay and len(result['entries']) == 2
    post_transfer('9.99', dict(body, amount='9.99'), key, expected=409)
    post_transfer('0.01', proof=bob, expected=404)
    assert Decimal(oldest(alice)['balance']) == before - Decimal('1.23')
    # Populate enough real entries to verify server-side history paging in the UI.
    for _ in range(12):
        post_transfer('0.01')
    assert Decimal(oldest(alice)['balance']) + Decimal(oldest(bob)['balance']) == initial_total
    history = request(GATEWAY + '/api/v1/accounts/' + source['id'] + '/transactions?page=0&size=10', token=alice)
    assert len(history['items']) == 10 and history['totalElements'] >= 14
    request(GATEWAY + '/api/v1/accounts/' + source['id'] + '/transactions', token=bob, expected=404)
    request(GATEWAY + '/api/v1/accounts/' + source['id'] + '/transactions?size=101', token=alice, expected=400)
    loan_token = grant({'grant_type': 'client_credentials', 'client_id': 'loan-service',
                        'scope': 'internal:accounts:loans:disburse internal:accounts:operations:read'}, ENV['LOAN_SERVICE_CLIENT_SECRET'])
    loan = {'operationId': str(uuid.uuid4()), 'loanId': str(uuid.uuid4()), 'accountId': source['id'], 'amount': '5.00', 'currency': 'AZN', 'description': 'Demo loan disbursement'}
    for _ in range(2):
        request(base + '/loan-disbursements', 'POST', loan, loan_token, extra_headers={'Idempotency-Key': 'loan:' + loan['loanId']})
    deposit_token = grant({'grant_type': 'client_credentials', 'client_id': 'deposit-service',
                           'scope': 'internal:accounts:deposits:fund'}, ENV['DEPOSIT_SERVICE_CLIENT_SECRET'])
    deposit = {'operationId': str(uuid.uuid4()), 'depositId': str(uuid.uuid4()), 'accountId': source['id'], 'amount': '1.00', 'currency': 'AZN', 'description': 'Demo deposit funding'}
    request(base + '/deposit-fundings', 'POST', deposit, deposit_token,
            extra_headers={'Idempotency-Key': 'deposit:' + deposit['depositId'], 'X-Customer-Authorization': 'Bearer ' + alice})
    request(base + '/' + loan['operationId'], token=transfer_token, expected=404)
    assert request(base + '/' + loan['operationId'], token=loan_token)['status'] == 'POSTED'
    assert Decimal(oldest(alice)['balance']) == before - Decimal('1.35') + Decimal('4.00')
    print('PASS real ledger: atomic transfer, idempotency, ownership proof, conservation, paged history, loan credit and deposit funding')


if __name__ == '__main__':
    main()
