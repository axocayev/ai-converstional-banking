#!/usr/bin/env python3
"""Run after Compose startup, customer/account seeding and realm provisioning."""
import json, time, uuid
from decimal import Decimal
from smoke import GATEWAY, KEYCLOAK, request, ENV

def main():
    import urllib.parse, urllib.request
    password = ENV['DEMO_USER_PASSWORD']
    payload = urllib.parse.urlencode({'client_id':'minibank-smoke','grant_type':'password','username':'demo','password':password,'scope':'openid deposits:open accounts:read'}).encode()
    with urllib.request.urlopen(urllib.request.Request(KEYCLOAK+'/realms/minibank/protocol/openid-connect/token',data=payload),timeout=15) as r: token=json.load(r)['access_token']
    products=request(GATEWAY+'/api/v1/deposits/products',token=token);assert {p['name'] for p in products} >= {'Standard Deposit','Premium Deposit'}
    owned=request(GATEWAY+'/api/v1/accounts',token=token);source=next(a for a in owned if a['status']=='ACTIVE' and a['currency']=='AZN' and Decimal(a['balance'])>=Decimal('100.00'))
    body={'productId':next(p['id'] for p in products if p['name']=='Standard Deposit'),'sourceAccountId':source['id'],'amount':'100.00','termMonths':6}
    key='smoke-deposit-'+str(uuid.uuid4());app=request(GATEWAY+'/api/v1/deposits/applications','POST',body,token,(201,202),{'Idempotency-Key':key})
    deadline=time.monotonic()+90
    while not app.get('depositAccountId') and time.monotonic()<deadline:
        time.sleep(1);app=request(GATEWAY+'/api/v1/deposits/applications/'+app['id'],token=token)
    assert app['status']=='FUNDED' and app['depositAccountId'],app
    deposit=request(GATEWAY+'/api/v1/deposits/'+app['depositAccountId'],token=token)
    assert deposit['applicationId']==app['id'] and Decimal(deposit['principal'])==Decimal('100.00')
    after=next(a for a in request(GATEWAY+'/api/v1/accounts',token=token) if a['id']==source['id'])
    assert Decimal(source['balance'])-Decimal(after['balance'])==Decimal('100.00')
    duplicate=request(GATEWAY+'/api/v1/deposits/applications','POST',body,token,201,{'Idempotency-Key':key});assert duplicate['id']==app['id']
    replay_balance=next(a for a in request(GATEWAY+'/api/v1/accounts',token=token) if a['id']==source['id'])
    assert Decimal(replay_balance['balance'])==Decimal(after['balance']), 'Duplicate request debited again'
    other_payload=urllib.parse.urlencode({'client_id':'minibank-smoke','grant_type':'password','username':'demo-other','password':ENV['DEMO_OTHER_CUSTOMER_PASSWORD'],'scope':'openid deposits:open accounts:read'}).encode()
    with urllib.request.urlopen(urllib.request.Request(KEYCLOAK+'/realms/minibank/protocol/openid-connect/token',data=other_payload),timeout=15) as r: other_token=json.load(r)['access_token']
    assert request(GATEWAY+'/api/v1/deposits/applications/'+app['id'],token=other_token,expected=404)['status']==404
    foreign=dict(body);foreign['sourceAccountId']=source['id']
    assert request(GATEWAY+'/api/v1/deposits/applications','POST',foreign,other_token,404,{'Idempotency-Key':'foreign-'+str(uuid.uuid4())})['code']=='ACCOUNT_NOT_FOUND'
    bad_term=dict(body);bad_term['termMonths']=12
    assert request(GATEWAY+'/api/v1/deposits/applications','POST',bad_term,token,400,{'Idempotency-Key':'term-'+str(uuid.uuid4())})['code']=='INVALID_TERM'
    print('PASS deposit: products, funding, current-account debit, customer history and idempotency')
if __name__=='__main__':main()
