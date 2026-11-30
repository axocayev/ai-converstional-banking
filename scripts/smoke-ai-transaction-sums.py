#!/usr/bin/env python3
"""Verify transaction sums through the running gateway using synthetic demo accounts."""
import json
import urllib.request
from decimal import Decimal
from dev_auth import user, CUSTOMER_SCOPES
from smoke import GATEWAY

token = user('demo', 'DEMO_USER_PASSWORD', CUSTOMER_SCOPES)
headers = {'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'}

def call(path, body=None):
    request = urllib.request.Request(GATEWAY + '/api/v1/' + path,
        data=None if body is None else json.dumps(body).encode(), headers=headers)
    with urllib.request.urlopen(request, timeout=180) as response:
        return json.load(response)

accounts = sorted(call('accounts'), key=lambda a: a['id'])
assert accounts, 'No demo accounts'
def verify_sum(result, index):
    answer = result['accountData']
    assert answer['status'] == 'OK', answer['status']
    assert answer['accounts'][0]['accountRef'] == f'account-{index+1}', answer
    rows = call('accounts/' + accounts[index]['id'] + '/transactions?page=0&size=5')['items']
    credit = sum((Decimal(str(t['amount'])) for t in rows if t['direction'] == 'CREDIT'), Decimal(0))
    debit = sum((Decimal(str(t['amount'])) for t in rows if t['direction'] == 'DEBIT'), Decimal(0))
    currency = accounts[index]['currency']
    text = answer['displayText']
    assert f'CREDIT {credit:.2f} {currency}' in text, text
    assert f'DEBIT {debit:.2f} {currency}' in text, text
    assert f'net {credit-debit:.2f} {currency}' in text, text
    assert not answer['transactions'], 'Sum request returned history rows'
    assert 'passage' not in result['answer'].lower(), result['answer']
    print(text, flush=True)

result = call('ai/chat', {'message': 'sum of last 5 transactions for account number 1', 'conversationId': None})
verify_sum(result, 0)
if len(accounts) > 1:
    result = call('ai/chat', {'message': 'sum of last 5 transactions', 'conversationId': result['conversationId']})
    assert result['accountData']['selectionRequired'], 'Reused the old account without asking'
    result = call('ai/chat', {'message': 'account-2', 'conversationId': result['conversationId']})
    verify_sum(result, 1)
    print('PASS new unnamed sum asks which account; account-2 sum matches its own ledger', flush=True)
else:
    print('PASS single-account sum matches ledger; multi-account live check skipped', flush=True)
