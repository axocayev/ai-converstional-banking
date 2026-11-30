import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { auth, initializeAuth, hasPermission, subscribeAuthProblems, reportAuthProblem, type AuthProblem, type CurrentUser, type Permission, type Role } from './auth';
import { request } from './api';

type AuthState = {
  loading: boolean; user: CurrentUser | null; problem: AuthProblem | null; error: string | null;
  login: () => Promise<void>; logout: () => Promise<void>; clearProblem: () => void;
  can: (permission: Permission) => boolean; hasRole: (role: Role) => boolean;
};
export const AuthContext = createContext<AuthState | undefined>(undefined);
export function AuthProvider({ children }: { children: ReactNode }) {
  const [loading, setLoading] = useState(true);
  const [user, setUser] = useState<CurrentUser | null>(null);
  const [problem, setProblem] = useState<AuthProblem | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    const unsubscribe = subscribeAuthProblems(value => {
      if (!active) return;
      setProblem(value);
      if (value !== 'forbidden') setUser(null);
    });
    const expire = async () => {
      try { await auth.updateToken(60); }
      catch { auth.clearToken(); reportAuthProblem('expired'); }
    };
    auth.onTokenExpired = () => { void expire(); };
    auth.onAuthLogout = () => { if (active) setUser(null); };
    initializeAuth().then(async signedIn => {
      if (signedIn) {
        const current = await request<CurrentUser>('me');
        if (active) setUser(current);
      }
    }).catch(() => { if (active) setError('Unable to connect to MiniBank. Check the identity and customer services, then reload.'); })
      .finally(() => { if (active) setLoading(false); });
    const timer = window.setInterval(() => { if (auth.authenticated) void expire(); }, 20_000);
    return () => { active = false; unsubscribe(); window.clearInterval(timer); auth.onTokenExpired = undefined; auth.onAuthLogout = undefined; };
  }, []);
  const clearProblem = useCallback(() => setProblem(null), []);
  const value: AuthState = {
    loading, user, problem, error, clearProblem,
    login: () => auth.login({ redirectUri: `${window.location.origin}/` }),
    logout: () => auth.logout({ redirectUri: `${window.location.origin}/login` }),
    can: permission => hasPermission(user, permission), hasRole: role => user?.roles.includes(role) ?? false,
  };
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth requires AuthProvider');
  return context;
}
