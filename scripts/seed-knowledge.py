#!/usr/bin/env python3
"""Upload synthetic seed documents through the real admin/scanner/embedding pipeline; no SQL bypass."""
import json
import uuid
from pathlib import Path
import urllib.request
from smoke import GATEWAY, request
from dev_auth import user

def upload(token, path, metadata):
    boundary='minibank-'+uuid.uuid4().hex
    header=('--'+boundary+'\r\nContent-Disposition: form-data; name="metadata"\r\nContent-Type: application/json\r\n\r\n'+json.dumps(metadata)+'\r\n--'+boundary+'\r\nContent-Disposition: form-data; name="file"; filename="'+path.name+'"\r\nContent-Type: text/markdown\r\n\r\n').encode()
    body=header+path.read_bytes()+('\r\n--'+boundary+'--\r\n').encode()
    req=urllib.request.Request(GATEWAY+'/api/v1/knowledge/documents',data=body,headers={'Authorization':'Bearer '+token,'Content-Type':'multipart/form-data; boundary='+boundary},method='POST')
    with urllib.request.urlopen(req,timeout=180) as response:return json.load(response)

def main():
    token=user('demo-admin','DEMO_ADMIN_PASSWORD','knowledge:manage knowledge:read')
    existing=request(GATEWAY+'/api/v1/knowledge/documents',token=token)
    root=Path(__file__).resolve().parents[1]
    manifest=json.loads((root/'docs/knowledge-seed/manifest.json').read_text())
    for entry in manifest:
        matches=[row for row in existing if row['title']==entry['title']]
        if matches:
            print('SKIP existing synthetic seed:',entry['title']);continue
        result=upload(token,root/'docs/knowledge-seed'/entry['file'],{k:entry[k] for k in ('title','classification','effectiveDate','requiredPermissions')})
        print('SEEDED',result['title'],result['documentId'])

if __name__=='__main__':main()
