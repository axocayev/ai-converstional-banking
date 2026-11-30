import { expect, it, vi } from 'vitest';
const init = vi.hoisted(() => vi.fn().mockResolvedValue(false));
vi.mock('keycloak-js', () => ({ default: class { init = init; } }));
import { initializeAuth, hasPermission, type CurrentUser } from './auth';

it('initializes the standard PKCE flow once', async () => {
  await Promise.all([initializeAuth(), initializeAuth()]);
  expect(init).toHaveBeenCalledTimes(1);
  expect(init).toHaveBeenCalledWith(expect.objectContaining({ flow: 'standard', pkceMethod: 'S256', onLoad: 'check-sso' }));
});
it('uses granted permissions from the current-user endpoint', () => {
  const user: CurrentUser = { subject: 'operator', customerId: null, username: 'operator', roles: ['BANK_OPERATOR'], permissions: ['applications:review'] };
  expect(hasPermission(user, 'applications:review')).toBe(true);
  expect(hasPermission(user, 'loans:approve')).toBe(false);
  expect(hasPermission(null, 'accounts:read')).toBe(false);
});
