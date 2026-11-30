import { expect, it, vi } from 'vitest';
vi.mock('keycloak-js', () => ({ default: class {} }));
import { accessDestination } from './ProtectedRoute';
import type { useAuth } from './AuthContext';

function session(overrides: Partial<ReturnType<typeof useAuth>> = {}): ReturnType<typeof useAuth> {
  return { loading: false, user: { subject: 'alice', customerId: 'id', username: 'alice', roles: ['CUSTOMER'], permissions: [] },
    problem: null, error: null, login: vi.fn(), logout: vi.fn(), clearProblem: vi.fn(), can: () => false, hasRole: () => false, ...overrides };
}
it('allows a role and scope authorized workspace', () => {
  expect(accessDestination(session({ hasRole: () => true, can: () => true }), 'BANK_OPERATOR', 'applications:review')).toBeNull();
});
it('denies a role or permission mismatch', () => {
  expect(accessDestination(session(), 'BANK_OPERATOR')).toBe('/403');
  expect(accessDestination(session({ hasRole: () => true }), 'BANK_OPERATOR', 'applications:review')).toBe('/403');
});
it('sends anonymous users to login', () => {
  expect(accessDestination(session({ user: null }))).toBe('/login');
});
it.each([['expired', '/session-expired'], ['unauthorized', '/401'], ['forbidden', '/403']] as const)(
  'keeps %s distinct from other session states', (problem, destination) => {
    expect(accessDestination(session({ problem }))).toBe(destination);
  });

it('allows either scoped loan approval or review while preserving the operator role guard', () => {
  const anyPermissions = ['applications:review', 'loans:approve'] as const;
  expect(accessDestination(session({ hasRole: () => true, can: p => p === 'loans:approve' }), 'BANK_OPERATOR', undefined, anyPermissions)).toBeNull();
  expect(accessDestination(session({ hasRole: () => true }), 'BANK_OPERATOR', undefined, anyPermissions)).toBe('/403');
  expect(accessDestination(session({ can: () => true }), 'BANK_OPERATOR', undefined, anyPermissions)).toBe('/403');
});
