#!/usr/bin/env python3
"""Real-Keycloak card lifecycle, ownership and scoped-operator smoke checks.

Run after realm provisioning and seed-dev-customers.py. This creates synthetic cards only.
"""
import re
import uuid
from smoke import GATEWAY, request
from dev_auth import user, CUSTOMER_SCOPES


def main():
    customer=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
    other=user('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD',CUSTOMER_SCOPES)
    operator=user('operator','DEMO_OPERATOR_PASSWORD','applications:review cards:approve customers:read')
    review=user('operator','DEMO_OPERATOR_PASSWORD','applications:review customers:read')
    base=GATEWAY+'/api/v1/cards'
    products=request(base+'/products',token=customer)
    assert {p['name'] for p in products} >= {'Standard Debit','Premium Debit'}
    assert all(isinstance(p['annualFee'],str) for p in products)
    account=request(GATEWAY+'/api/v1/accounts','POST',{'currency':'AZN'},customer,201)
    foreign=request(GATEWAY+'/api/v1/accounts','POST',{'currency':'AZN'},other,201)
    body={'accountId':account['id'],'productId':products[0]['id']}
    key='card-smoke:'+str(uuid.uuid4())
    order=request(base+'/orders','POST',body,customer,201,{'Idempotency-Key':key})
    assert order['status']=='REQUESTED'
    replay=request(base+'/orders','POST',body,customer,201,{'Idempotency-Key':key})
    assert replay['id']==order['id']
    request(base+'/orders','POST',dict(body,accountId=foreign['id']),customer,409,{'Idempotency-Key':key})
    request(base+'/orders','POST',dict(body,accountId=foreign['id']),customer,404,{'Idempotency-Key':key+':foreign'})
    request(base+'/orders/'+order['id'],token=other,expected=404)
    request(base+'/orders?customerId='+order['customerId'],token=other,expected=400)
    assert any(o['id']==order['id'] for o in request(base+'/orders/review',token=review)['content'])
    approve=base+'/orders/'+order['id']+'/approve'
    for denied in [customer,review]: request(approve,'POST',{},denied,403)
    for _ in range(2): assert request(approve,'POST',{},operator)['status']=='ISSUED'
    cards=[c for c in request(base,token=customer) if c['orderId']==order['id']]
    assert len(cards)==1
    card=cards[0]
    assert re.fullmatch(r'\*{4} \*{4} \*{4} [0-9]{4}',card['maskedNumber'])
    assert not {'pan','cvv','pin','number'}.intersection(card)
    assert card['status']=='INACTIVE'
    request(base+'/'+card['id']+'/activate','POST',{},other,404)
    for _ in range(2): assert request(base+'/'+card['id']+'/activate','POST',{},customer)['status']=='ACTIVE'
    second=request(base+'/orders','POST',body,customer,201,{'Idempotency-Key':key+':reject'})
    rejected=request(base+'/orders/'+second['id']+'/reject','POST',{'reason':'Demo rejection'},operator)
    assert rejected['status']=='REJECTED'
    request(base+'/orders/'+second['id']+'/approve','POST',{},operator,409)
    print('PASS card products, idempotent order, ownership, scoped approval/rejection, masked-only issuance and activation')


if __name__=='__main__': main()
