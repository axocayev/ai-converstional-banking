#!/usr/bin/env python3
"""Migrate existing MiniBank databases to schemas. Requires exclusive maintenance access."""
import argparse
import os
from pathlib import Path
import subprocess
from datetime import datetime, timezone
ROOT=Path(__file__).resolve().parents[1]
SERVICES=['customer','account','card','transfer','loan','deposit','keycloak']
def run(args,**kwargs):
    return subprocess.run(args,cwd=ROOT,check=True,**kwargs)
def sql(statement):
    run(['docker','compose','exec','-T','postgres','sh','-c','exec psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d minibank'],input=statement.encode())
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--confirm-maintenance',action='store_true')
    args=parser.parse_args()
    if not args.confirm_maintenance:parser.error('Pass --confirm-maintenance to stop services, back up legacy databases and migrate to EMPTY target schemas')
    env={}
    for line in (ROOT/'.env').read_text().splitlines():
        if line.strip() and not line.startswith('#'):
            key,value=line.split('=',1);env[key]=value
    roles=[env[n.upper()+'_DB_USER'] for n in SERVICES]
    if len(set(roles))!=len(roles):raise SystemExit('Each service must have a distinct PostgreSQL role')
    backup=ROOT/'backups'/datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
    backup.mkdir(parents=True,mode=0o700)
    # Verify all legacy containers before stopping application traffic.
    for n in SERVICES:run(['docker','inspect','--format','{{.State.Running}}',f'minibank-{n}-db-1'],stdout=subprocess.DEVNULL)
    run(['docker','compose','stop','frontend','api-gateway','customer-service','account-service','card-service','transfer-service','loan-service','deposit-service','keycloak'])
    for n in SERVICES:
        file=backup/(n+'.dump')
        with file.open('wb') as out:
            file.chmod(0o600)
            run(['docker','exec',f'minibank-{n}-db-1','sh','-c','exec pg_dump -Fc --no-owner --no-acl -U "$POSTGRES_USER" -d "$POSTGRES_DB" --schema=public'],stdout=out)
    run(['docker','compose','up','-d','--wait','postgres'])
    # Refuse to overwrite any target data. Restore each archive into a temporary public
    # namespace, then rename the namespace; PostgreSQL preserves object dependencies.
    sql("DO $$ BEGIN IF EXISTS (SELECT 1 FROM pg_tables WHERE schemaname IN ('customer','account','card','transfer','loan','deposit','keycloak')) THEN RAISE EXCEPTION 'Target schemas must be empty'; END IF; END $$;")
    for n,role in zip(SERVICES,roles):
        ident='"'+role.replace('"','""')+'"'
        sql(f'DROP SCHEMA IF EXISTS public; DROP SCHEMA "{n}"; GRANT CREATE ON DATABASE minibank TO {ident};')
        with (backup/(n+'.dump')).open('rb') as src:
            run(['docker','compose','exec','-T','postgres','sh','-c','exec pg_restore --exit-on-error --no-owner --no-acl --role "$1" -U "$POSTGRES_USER" -d minibank','restore',role],stdin=src)
        sql(f'ALTER SCHEMA public RENAME TO "{n}"; REVOKE CREATE ON DATABASE minibank FROM {ident};')
    print('Migration completed. Backups:',backup)
    print('Legacy volumes retained. Rebuild and start with docker compose up --build -d --wait.')
if __name__=='__main__':main()
