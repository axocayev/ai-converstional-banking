#!/usr/bin/env python3
"""Small opt-in recall@k evaluation against seeded synthetic documents and real embeddings."""
import argparse
import json
from pathlib import Path
from smoke import GATEWAY,request
from dev_auth import user,CUSTOMER_SCOPES

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--k',type=int,default=3,choices=range(1,21))
    parser.add_argument('--minimum-recall',type=float,default=1.0)
    parser.add_argument('--hybrid',action='store_true')
    parser.add_argument('--verify-chat',action='store_true',help='Also require a source-verified chat answer for each synthetic case')
    args=parser.parse_args()
    if not 0<=args.minimum_recall<=1:parser.error('minimum recall must be between 0 and 1')
    token=user('demo','DEMO_USER_PASSWORD',CUSTOMER_SCOPES)
    cases=json.loads((Path(__file__).resolve().parents[1]/'docs/knowledge-seed/retrieval-cases.json').read_text())
    recalls=[];verified=[]
    for index,case in enumerate(cases):
        rows=request(GATEWAY+'/api/v1/knowledge/query','POST',{'text':case['query'],'limit':args.k,'hybrid':args.hybrid},token)
        assert all(row['classification'] in ('PUBLIC','CUSTOMER') for row in rows),'Unauthorized classification in retrieval'
        found={row['title'] for row in rows};expected=set(case['expectedTitles'])
        recall=len(expected&found)/len(expected);recalls.append(recall)
        report={'case':index+1,'recall':recall,'retrievedChunks':len(rows)}
        if args.verify_chat:
            reply=request(GATEWAY+'/api/v1/ai/chat','POST',{'message':case['query']},token)
            verification=reply.get('verification') or {}
            passed=verification.get('status')=='VERIFIED' and 1<=verification.get('attempts',0)<=2 and verification.get('documentId') in {row['documentId'] for row in rows if row['title'] in expected}
            verified.append(passed);report['sourceVerifiedAnswer']=passed
        print(json.dumps(report))
    average=sum(recalls)/len(recalls)
    print(json.dumps({'recallAt':args.k,'meanRecall':average,'cases':len(cases),'hybrid':args.hybrid}))
    if verified:print(json.dumps({'verifiedAnswerRate':sum(verified)/len(verified),'cases':len(verified)}))
    if average<args.minimum_recall or (verified and not all(verified)):raise SystemExit(1)

if __name__=='__main__':main()
