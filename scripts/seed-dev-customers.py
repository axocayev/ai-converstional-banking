#!/usr/bin/env python3
"""Provision synthetic profiles through authenticated APIs, preserving real Keycloak subjects."""
import json
import base64
from smoke import ROOT, GATEWAY, request
from dev_auth import user, CUSTOMER_SCOPES


def main():
    admin = user('demo-admin', 'DEMO_ADMIN_PASSWORD', 'users:manage customers:read customers:manage')
    operator = user('operator', 'DEMO_OPERATOR_PASSWORD', 'customers:read')
    operator_subject = json.loads(base64.urlsafe_b64decode(operator.split('.')[1] + '==='))['sub']
    assigned = []
    samples = json.loads((ROOT / 'infra/docker/keycloak/dev/customer-samples.json').read_text())
    for sample in samples:
        token = user(sample['username'], sample['passwordEnv'], CUSTOMER_SCOPES)
        current = request(GATEWAY + '/api/v1/customers/me', token=token, expected=(200, 404))
        if 'id' not in current:
            payload = {name: sample[name] for name in ['firstName', 'lastName', 'email', 'phone']}
            current = request(GATEWAY + '/api/v1/customers', 'POST', payload, token, 201)
        elif current['status'] == 'ACTIVE' and not current['phone']:
            current = request(GATEWAY + '/api/v1/customers/me', 'PATCH', {'phone': sample['phone'], 'version': current['version']}, token)
        assigned.append(current['id'])
        if sample['status'] == 'BLOCKED' and current['status'] != 'BLOCKED':
            request(GATEWAY + '/api/v1/customers/' + current['id'] + '/status', 'PATCH',
                    {'status': 'BLOCKED', 'reason': 'Development blocked-customer scenario', 'version': current['version']}, admin)
        # Existing contact data and operator decisions are otherwise preserved; no automatic unblocking.
        print('Ready development customer: ' + sample['username'])
    request(GATEWAY + '/api/v1/users/' + operator_subject + '/scope', 'PUT', {'customerIds': assigned}, admin)


if __name__ == '__main__':
    main()
