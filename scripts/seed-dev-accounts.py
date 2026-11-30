#!/usr/bin/env python3
"""Open demo accounts as real customers, then run a local-only account-service funding CLI.

The CLI selects the oldest account for each signed subject and funds it exactly once.
No public or internal HTTP endpoint can perform development initialization.
"""
import argparse
import subprocess
import uuid
from smoke import GATEWAY, ROOT, request
from dev_auth import user, CUSTOMER_SCOPES


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prepare-only', action='store_true', help='Print validated subject IDs for a separate trusted CLI invocation')
    args = parser.parse_args()
    subjects = []
    for username, password in [('demo', 'DEMO_USER_PASSWORD'), ('demo-other', 'DEMO_OTHER_CUSTOMER_PASSWORD')]:
        token = user(username, password, CUSTOMER_SCOPES)
        current = request(GATEWAY + '/api/v1/me', token=token)
        subjects.append(str(uuid.UUID(current['subject'])))
        accounts = request(GATEWAY + '/api/v1/accounts', token=token)
        for _ in range(max(0, 2 - len(accounts))):
            request(GATEWAY + '/api/v1/accounts', 'POST', {'currency': 'AZN'}, token, 201)
    values = ','.join(subjects)
    if args.prepare_only:
        print(values)
        return
    subprocess.run(['docker', 'compose', 'exec', '-T', '-e', 'DEV_FUNDING_SUBJECTS=' + values, 'account-service',
                    'java', '-jar', '/app/app.jar', '--server.port=0', '--spring.profiles.active=dev-funding',
                    '--minibank.dev-funding.enabled=true'], cwd=ROOT, check=True)
    for username, password in [('demo', 'DEMO_USER_PASSWORD'), ('demo-other', 'DEMO_OTHER_CUSTOMER_PASSWORD')]:
        token = user(username, password, CUSTOMER_SCOPES)
        accounts = sorted(request(GATEWAY + '/api/v1/accounts', token=token), key=lambda a: (a['createdAt'], a['id']))
        first, second = accounts[:2]
        result = request(GATEWAY + '/api/v1/transfers', 'POST', {'sourceAccountId': first['id'], 'destinationAccountId': second['id'], 'amount': '250.00', 'currency': 'AZN'}, token, (201, 202), {'Idempotency-Key': 'demo-seed-split:' + first['id']})
        if result.get('status') != 'COMPLETED':
            raise SystemExit('Seed split is pending; restore dependencies and rerun with the same durable key.')
    print('Fresh demo: two accounts per customer, 750.00 and 250.00 AZN. Replays preserve subsequent spending.')


if __name__ == '__main__':
    main()
