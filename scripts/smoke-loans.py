#!/usr/bin/env python3
"""Real-Keycloak loan catalogue/application/decision/ledger smoke; local synthetic demo only."""
from decimal import Decimal
import time
import uuid
from smoke import GATEWAY, request
from dev_auth import user, CUSTOMER_SCOPES


def main():
    customer=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
    other=user('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD',CUSTOMER_SCOPES)
    operator=user('operator','DEMO_OPERATOR_PASSWORD','loans:approve applications:review customers:read')
    admin=user('admin','DEMO_ADMIN_PASSWORD','loans:approve')
    review_only=user('operator','DEMO_OPERATOR_PASSWORD','applications:review customers:read')
    base=GATEWAY+'/api/v1/loans'
    products=request(base+'/products?size=100',token=customer)['items']
    assert {p['name'] for p in products}>={'Personal Loan','Express Loan'}
    product=next(p for p in products if p['name']=='Personal Loan')
    account=request(GATEWAY+'/api/v1/accounts','POST',{'currency':'AZN'},customer,201)
    body={'productId':product['id'],'disbursementAccountId':account['id'],'amount':'1000.00','termMonths':12}
    key='loan-smoke:'+str(uuid.uuid4())
    application=request(base+'/applications','POST',body,customer,201,{'Idempotency-Key':key})
    assert application['monthlyPayment']=='88.85' and application['annualInterestRate']=='12.0000'
    assert request(base+'/applications','POST',body,customer,201,{'Idempotency-Key':key})['id']==application['id']
    request(base+'/applications/'+application['id'],token=other,expected=404)
    request(base+'/applications','POST',body,other,404,{'Idempotency-Key':key+':foreign'})
    request(base+'/applications','POST',dict(body,amount='1.00'),customer,422,{'Idempotency-Key':key+':invalid'})
    approval=base+'/applications/'+application['id']+'/approve'
    request(approval,'POST',{},customer,403);request(approval,'POST',{},review_only,403)
    result=request(approval,'POST',{},admin,(200,202))
    deadline=time.monotonic()+90
    while result['status']=='APPROVED' and result['disbursementStatus']=='PENDING' and time.monotonic()<deadline:
        time.sleep(1);result=request(approval,'POST',{},operator,(200,202))
    assert result['status']=='DISBURSED',result
    assert request(approval,'POST',{},operator)['status']=='DISBURSED'
    assert Decimal(request(GATEWAY+'/api/v1/accounts/'+account['id'],token=customer)['balance'])==Decimal('1000.00')
    loans=request(base+'?size=100',token=customer)['items']
    matching=[l for l in loans if l['applicationId']==application['id']];assert len(matching)==1
    assert matching[0]['remainingPrincipal']=='1000.00' and matching[0]['status']=='ACTIVE'
    audit=request(base+'/applications/'+application['id']+'/audit',token=customer)['items']
    assert {a['action'] for a in audit}=={'SUBMITTED','APPROVED','DISBURSED'}
    second=request(base+'/applications','POST',body,customer,201,{'Idempotency-Key':key+':reject'})
    request(base+'/applications/'+second['id']+'/reject','POST',{'reason':'Simulated demo rejection'},operator)
    request(base+'/applications/'+second['id']+'/approve','POST',{},operator,409)
    assert Decimal(request(GATEWAY+'/api/v1/accounts/'+account['id'],token=customer)['balance'])==Decimal('1000.00')
    print('PASS loan products, quote, idempotent application, admin/operator authority, one ledger credit, balance, audit and rejection')


if __name__=='__main__': main()
