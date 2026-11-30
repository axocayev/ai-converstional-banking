#!/usr/bin/env python3
"""Complete and verify the idempotent opening split after the trusted funding CLI."""
from smoke import request, GATEWAY, KEYCLOAK
from dev_auth import user, CUSTOMER_SCOPES
import urllib.request
import urllib.parse

def main():
    for name,password in [('demo','DEMO_USER_PASSWORD'),('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD')]:
        token=user(name,password,CUSTOMER_SCOPES)
        accounts=sorted(request(GATEWAY+'/api/v1/accounts',token=token),key=lambda a:(a['createdAt'],a['id']))
        assert len(accounts)==2, 'Expected two freshly seeded accounts'
        result=request(GATEWAY+'/api/v1/transfers','POST',{'sourceAccountId':accounts[0]['id'],'destinationAccountId':accounts[1]['id'],'amount':'250.00','currency':'AZN'},token,(201,202),{'Idempotency-Key':'demo-seed-split:'+accounts[0]['id']})
        assert result['status']=='COMPLETED', 'Opening split remains pending'
        balances=sorted(a['balance'] for a in request(GATEWAY+'/api/v1/accounts',token=token))
        assert balances==['250.00','750.00'], 'Expected fresh opening balances'
        print(name,balances)
    for origin in ['http://localhost:3000/','http://127.0.0.1:3000/']:
        url=KEYCLOAK+'/realms/minibank/protocol/openid-connect/auth?'+urllib.parse.urlencode({'client_id':'internet-banking','redirect_uri':origin,'response_type':'code','scope':'openid','code_challenge':'a'*43,'code_challenge_method':'S256'})
        with urllib.request.urlopen(url,timeout=15) as response: assert response.status==200
        print('Login redirect accepted:',origin)
if __name__=='__main__': main()
