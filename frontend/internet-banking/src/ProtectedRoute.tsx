import { Navigate } from 'react-router-dom';
import { Spin } from 'antd';
import type { ReactNode } from 'react';
import type { Permission, Role } from './auth';
import { useAuth } from './AuthContext';

type Session = ReturnType<typeof useAuth>;
export function accessDestination(session: Session, role?: Role, permission?: Permission, anyPermissions?: readonly Permission[]): string | null {
  if (session.problem === 'expired') return '/session-expired';
  if (session.problem === 'unauthorized') return '/401';
  if (session.problem === 'forbidden') return '/403';
  if (!session.user) return '/login';
  if ((role && !session.hasRole(role)) || (permission && !session.can(permission)) || (anyPermissions && !anyPermissions.some(p => session.can(p)))) return '/403';
  return null;
}
export default function ProtectedRoute({ children, role, permission, anyPermissions }: { children: ReactNode; role?: Role; permission?: Permission; anyPermissions?: readonly Permission[] }) {
  const session = useAuth();
  if (session.loading) return <div className="welcome"><Spin tip="Loading session" /></div>;
  const destination = accessDestination(session, role, permission, anyPermissions);
  if (destination) return <Navigate to={destination} replace />;
  return children;
}
