#!/usr/bin/env python3
"""Real-Keycloak end-to-end transfers; requires funded demo accounts and the updated stack."""
import concurrent.futures
from decimal import Decimal
import json
import time
import urllib.request
import urllib.error
import uuid
from smoke import GATEWAY, request
from dev_auth import user, CUSTOMER_SCOPES


def main():
    alice=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
    bob=user('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD',CUSTOMER_SCOPES)
    base=GATEWAY+'/api/v1/transfers'
    accounts=request(GATEWAY+'/api/v1/accounts',token=alice)
    source=next((a for a in accounts if Decimal(a['balance'])>=Decimal('5.00')),None)
    assert source, 'Run seed-dev-accounts.py before this check'
    destination=request(GATEWAY+'/api/v1/accounts','POST',{'currency':'AZN'},bob,201)
    before=Decimal(request(GATEWAY+'/api/v1/accounts/'+source['id'],token=alice)['balance'])
    body={'sourceAccountId':source['id'],'destinationAccountId':destination['id'],'amount':'1.23','currency':'AZN'}
    key='transfer-smoke:'+str(uuid.uuid4())
    result=request(base,'POST',body,alice,(201,202),{'Idempotency-Key':key})
    deadline=time.monotonic()+90
    while result['status']=='PENDING' and time.monotonic()<deadline:
        time.sleep(1)
        result=request(base,'POST',body,alice,(201,202),{'Idempotency-Key':key})
    assert result['status']=='COMPLETED', result
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        replies=list(pool.map(lambda _: request(base,'POST',body,alice,(201,202),{'Idempotency-Key':key}),range(6)))
    assert all(r['id']==result['id'] and r['operationId']==result['operationId'] for r in replies)
    assert Decimal(request(GATEWAY+'/api/v1/accounts/'+source['id'],token=alice)['balance'])==before-Decimal('1.23')
    assert Decimal(request(GATEWAY+'/api/v1/accounts/'+destination['id'],token=bob)['balance'])==Decimal('1.23')
    request(base,'POST',dict(body,amount='2.00'),alice,409,{'Idempotency-Key':key})
    request(base+'/'+result['id'],token=bob,expected=404)
    request(base,'POST',body,bob,404,{'Idempotency-Key':key+':foreign'})
    request(base,'POST',body,alice,400)
    empty=request(GATEWAY+'/api/v1/accounts','POST',{'currency':'AZN'},alice,201)
    failure_key=key+':insufficient'
    insufficient=request(base,'POST',dict(body,sourceAccountId=empty['id']),alice,409,{'Idempotency-Key':failure_key})
    assert insufficient['code']=='INSUFFICIENT_FUNDS'
    rows=request(base,token=alice)
    failed=next(t for t in rows if t['idempotencyKey']==failure_key)
    assert failed['status']=='FAILED' and failed['completedAt'] is None
    history=request(GATEWAY+'/api/v1/accounts/'+source['id']+'/transactions',token=alice)
    assert any(e['operationId']==result['operationId'] and e['direction']=='DEBIT' for e in history['items'])
    print('PASS transfer-service -> account-service: cross-customer transfer, stable concurrent retries, conserved balances, ledger, ownership and terminal insufficient funds')


if __name__=='__main__': main()
