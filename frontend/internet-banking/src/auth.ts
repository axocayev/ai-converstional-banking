import Keycloak from 'keycloak-js';

export const permissions = ['customers:read', 'customers:manage', 'accounts:read', 'accounts:open', 'transfers:create', 'cards:order', 'cards:approve', 'loans:apply',
  'loans:approve', 'deposits:open', 'applications:review', 'products:manage', 'users:manage', 'knowledge:read', 'knowledge:manage'] as const;
export type Permission = typeof permissions[number];
export type Role = 'CUSTOMER' | 'BANK_OPERATOR' | 'ADMIN';
export type CurrentUser = { subject: string; customerId: string | null; username: string; roles: Role[]; permissions: string[] };
export const auth = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL ?? 'http://localhost:8180',
  realm: 'minibank', clientId: 'internet-banking',
});
// keycloak-js keeps access and refresh tokens in memory. No browser storage persistence.
let initialization: Promise<boolean> | undefined;
export function initializeAuth() {
  return initialization ??= auth.init({ onLoad: 'check-sso', flow: 'standard', pkceMethod: 'S256',
    checkLoginIframe: false, scope: `openid ${permissions.join(' ')}` });
}
export function hasPermission(user: CurrentUser | null, permission: Permission) {
  return user?.permissions.includes(permission) ?? false;
}
export type AuthProblem = 'unauthorized' | 'forbidden' | 'expired';
const listeners = new Set<(problem: AuthProblem) => void>();
export function reportAuthProblem(problem: AuthProblem) { listeners.forEach(listener => listener(problem)); }
export function subscribeAuthProblems(listener: (problem: AuthProblem) => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}
