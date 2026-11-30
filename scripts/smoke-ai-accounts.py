import sys,json,urllib.request,time
sys.path.insert(0,'scripts')
from dev_auth import user,CUSTOMER_SCOPES
from decimal import Decimal
token=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
headers={'Authorization':'Bearer '+token,'Content-Type':'application/json'}
def call(path,body=None):
 r=urllib.request.Request('http://api-gateway:8080/api/v1/'+path,data=None if body is None else json.dumps(body).encode(),headers=headers)
 return json.load(urllib.request.urlopen(r,timeout=180))
accounts=sorted(call('accounts'),key=lambda a:a['id']);session=None
def chat(message):
 global session
 result=call('ai/chat',{'message':message,'conversationId':session});session=result['conversationId'];assert result.get('accountData'),result['answer'];return result['accountData']
a=chat('Show my accounts');assert len(a['accounts'])==len(accounts)
a=chat('What is my balance?');assert a['selectionRequired']
a=chat('Balance for first account');assert a['status']=='OK';assert Decimal(a['accounts'][0]['balance'])==Decimal(accounts[0]['balance'])
a=chat('What about my other account?');assert a['status']=='OK';assert Decimal(a['accounts'][0]['balance'])==Decimal(accounts[1]['balance'])
a=chat('Son 5 əməliyyat');assert a['status']=='OK',a['status'];assert len(a['transactions'])<=5
assert not any(x['id'] in a['displayText'] for x in accounts)
print('PASS live Qwen account list, selection, other-account followup, actual balances, Azerbaijani history and masked display')
