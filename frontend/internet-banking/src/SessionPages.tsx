import { Alert, Button, Card, Result, Typography } from 'antd';
import { Navigate, useNavigate } from 'react-router-dom';
import { useAuth } from './AuthContext';

export function Login() {
  const session = useAuth();
  if (!session.loading && session.user) return <Navigate to="/" replace />;
  return <div className="welcome"><Card>
    <Typography.Title>Welcome to MiniBank</Typography.Title>
    <Typography.Paragraph>Sign in securely to access your banking workspace.</Typography.Paragraph>
    {session.error && <Alert type="error" message={session.error} style={{ marginBottom: 16 }} />}
    <Button type="primary" loading={session.loading} onClick={() => void session.login()}>Sign in</Button>
  </Card></div>;
}
export function SessionPage({ kind }: { kind: '401' | '403' | 'expired' }) {
  const session = useAuth();
  const navigate = useNavigate();
  const title = kind === '403' ? 'Access denied' : kind === 'expired' ? 'Your session has expired' : 'Sign-in required';
  const description = kind === '403' ? 'Your role or granted permissions do not allow this action.' : 'Please sign in again to continue securely.';
  return <div className="welcome"><Result status={kind === '403' ? '403' : 'warning'} title={title} subTitle={description}
    extra={kind === '403' && session.user ? <Button type="primary" onClick={() => { session.clearProblem(); navigate('/'); }}>Return to workspace</Button>
      : <Button type="primary" onClick={() => void session.login()}>Sign in again</Button>} /></div>;
}
export function Logout() {
  const { logout } = useAuth();
  return <Button onClick={() => void logout()}>Sign out</Button>;
}
