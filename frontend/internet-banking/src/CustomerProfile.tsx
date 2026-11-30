import { useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Form, Input, Space, Spin } from 'antd';
import { ApiError, request } from './api';

type Profile = { id: string; customerNumber: string; firstName: string; lastName: string; email: string;
  phone: string | null; status: 'ACTIVE' | 'BLOCKED'; createdAt: string; updatedAt: string; version: number };
type Fields = { firstName: string; lastName: string; email: string; phone?: string };

export default function CustomerProfile() {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string>();
  const [saved, setSaved] = useState(false);
  const [form] = Form.useForm<Fields>();
  async function load() {
    setLoading(true); setError(undefined);
    try {
      const value = await request<Profile>('customers/me'); setProfile(value);
      form.setFieldsValue({ firstName: value.firstName, lastName: value.lastName, email: value.email, phone: value.phone ?? undefined });
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) setProfile(null);
      else setError(e instanceof Error ? e.message : 'Unable to load your profile');
    } finally { setLoading(false); }
  }
  useEffect(() => { void load(); }, []);
  async function save(fields: Fields) {
    setLoading(true); setError(undefined); setSaved(false);
    const values = { ...fields, phone: fields.phone || undefined };
    try {
      const value = profile
        ? await request<Profile>('customers/me', { ...values, version: profile.version }, 'PATCH')
        : await request<Profile>('customers', values);
      setProfile(value); setSaved(true);
    } catch (e) { setError(e instanceof Error ? e.message : 'Unable to save your profile'); }
    finally { setLoading(false); }
  }
  return <Card title={profile ? 'My profile' : 'Register your customer profile'} extra={<Button onClick={() => void load()} disabled={loading}>Reload</Button>}>
    {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
    {saved && <Alert type="success" message="Your profile has been saved." style={{ marginBottom: 16 }} />}
    {profile?.status === 'BLOCKED' && <Alert type="warning" message="Your profile is blocked. Contact the bank to request a review." style={{ marginBottom: 16 }} />}
    {profile && <Descriptions size="small" column={1} items={[
      { key: 'number', label: 'Customer number', children: profile.customerNumber },
      { key: 'status', label: 'Status', children: profile.status },
    ]} style={{ marginBottom: 20 }} />}
    <Spin spinning={loading}><Form form={form} layout="vertical" onFinish={save} disabled={profile?.status === 'BLOCKED' || loading}>
      <Space align="start" wrap>
        <Form.Item name="firstName" label="First name" rules={[{ required: true, whitespace: true, max: 120 }]}><Input aria-label="First name" /></Form.Item>
        <Form.Item name="lastName" label="Last name" rules={[{ required: true, whitespace: true, max: 120 }]}><Input aria-label="Last name" /></Form.Item>
      </Space>
      <Form.Item name="email" label="Contact email" rules={[{ required: true, type: 'email', max: 254 }]}><Input aria-label="Contact email" /></Form.Item>
      <Form.Item name="phone" label="Phone (optional, international format)" rules={[{ pattern: /^\+[1-9][0-9]{7,14}$/, message: 'Use international format, for example +994500000001' }]}><Input aria-label="Phone" placeholder="+994500000001" /></Form.Item>
      <Button type="primary" htmlType="submit" loading={loading} disabled={profile?.status === 'BLOCKED'}>{profile ? 'Save profile' : 'Register profile'}</Button>
    </Form></Spin>
  </Card>;
}
