#!/usr/bin/env python3
"""Check an enabled AI foundation with real Keycloak authentication; never print tokens/prompts."""
import os
import time
from smoke import GATEWAY,request
from dev_auth import user,CUSTOMER_SCOPES
base=os.environ.get('AI_SERVICE_URL',GATEWAY).rstrip('/')
token=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
deadline=time.monotonic()+180
while True:
    try:
        request(base+'/api/v1/ai/health',expected=401)
        break
    except OSError:
        if time.monotonic()>deadline:raise SystemExit('AI HTTP listener did not start within 180 seconds')
        time.sleep(2)
while True:
    health=request(base+'/api/v1/ai/health',token=token,expected=(200,503))
    if health.get('status')=='UP':break
    if time.monotonic()>deadline:raise SystemExit('AI model/tool readiness did not pass within 180 seconds')
    time.sleep(3)
result=request(base+'/api/v1/ai/chat','POST',{'message':'Show my account balance and loan options.'},token)
assert result['model']=='qwen3:8b' and result['answer'].strip()
assert result['conversationId'] and result['correlationId']
followup=request(base+'/api/v1/ai/chat','POST',{'conversationId':result['conversationId'],'message':'What about deposits?'},token)
assert followup['conversationId']==result['conversationId']
other=user('demo-other','DEMO_OTHER_CUSTOMER_PASSWORD',CUSTOMER_SCOPES)
request(base+'/api/v1/ai/chat','POST',{'conversationId':result['conversationId'],'message':'Show accounts'},other,404)
request(base+'/api/v1/ai/chat','POST',{'message':'Bearer synthetic-test-token'},token,400)
print('PASS authenticated AI health/chat, correlation, graph routing, session continuation, ownership and token-input rejection')
