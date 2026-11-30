#!/usr/bin/env python3
"""Read-only live Keycloak/PostgreSQL delegation verification. Does not create financial operations."""
from smoke import request,ENV,SERVICE_URLS
from dev_auth import user,grant,CUSTOMER_SCOPES
alice=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
bob=user('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD',CUSTOMER_SCOPES)
def service(scope):return grant({'grant_type':'client_credentials','client_id':'ai-orchestrator-service','scope':scope},ENV['AI_TOOLS_CLIENT_SECRET'])
def delegated(token):return {'X-Customer-Authorization':'Bearer '+token}
account=SERVICE_URLS['account'];customer=SERVICE_URLS['customer']
identity=request(customer+'/api/v1/me',token=service('ai:customer:context'),extra_headers=delegated(alice))
assert identity['customerId']
outer=service('ai:accounts:read')
owned=request(account+'/api/v1/accounts',token=outer,extra_headers=delegated(alice))
other=request(account+'/api/v1/accounts',token=outer,extra_headers=delegated(bob))
assert owned and other
request(account+'/api/v1/accounts/'+owned[0]['id'],token=outer,extra_headers=delegated(bob),expected=404)
request(account+'/api/v1/accounts',token=outer,expected=401)
request(account+'/api/v1/accounts',token=service('ai:loans:read'),extra_headers=delegated(alice),expected=(401,403))
before={a['id']:a['balance'] for a in owned}
preview=request(account+'/api/v1/accounts/transfer-preview','POST',{'sourceAccountId':owned[0]['id'],'destinationAccountId':other[0]['id'],'amount':'1.00','currency':'AZN'},service('ai:transfers:preview'),extra_headers=delegated(alice))
assert preview['status']=='ADVISORY_ONLY'
after={a['id']:a['balance'] for a in request(account+'/api/v1/accounts',token=outer,extra_headers=delegated(alice))}
assert before==after
request(SERVICE_URLS['loan']+'/api/v1/loans?size=10',token=service('ai:loans:read'),extra_headers=delegated(alice))
request(SERVICE_URLS['deposit']+'/api/v1/deposits?size=10',token=service('ai:deposits:read'),extra_headers=delegated(alice))
print('PASS live scoped OAuth delegation, canonical identity, cross-customer denial, minimal preview, unchanged balances and loan/deposit reads')
