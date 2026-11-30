import { useEffect, useState } from 'react';
import { Alert, Button, Card, Drawer, Space, Table, Tag, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import { request } from './api';
import { useAuth } from './AuthContext';

type Account = { id: string; accountNumber: string; currency: string; balance: string; status: string; createdAt: string };
type Transaction = { id: string; operationId: string; direction: 'DEBIT' | 'CREDIT'; amount: string; currency: string; bookingTime: string; description: string };
type Page = { items: Transaction[]; page: number; size: number; totalElements: number; totalPages: number };

function AccountHistory({ account }: { account: Account }) {
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(10);
  const [data, setData] = useState<Page>();
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string>();
  useEffect(() => {
    let active = true;
    setLoading(true); setError(undefined);
    request<Page>(`accounts/${account.id}/transactions?page=${page}&size=${size}`)
      .then(value => { if (active) setData(value); })
      .catch(e => { if (active) setError(e instanceof Error ? e.message : 'Unable to load transactions'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [account.id, page, size]);
  return <>
    <Typography.Paragraph>Account {account.accountNumber} · {account.currency}</Typography.Paragraph>
    {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
    <Table<Transaction> rowKey="id" aria-label="Account transactions" loading={loading} dataSource={data?.items ?? []} scroll={{ x: 750 }}
      locale={{ emptyText: 'No transactions yet' }} columns={[
        { title: 'Booked', dataIndex: 'bookingTime', render: (value: string) => new Date(value).toLocaleString() },
        { title: 'Direction', dataIndex: 'direction', render: (value: string) => <Tag color={value === 'DEBIT' ? 'red' : 'green'}>{value === 'DEBIT' ? 'Debit' : 'Credit'}</Tag> },
        { title: 'Amount', render: (_: unknown, entry: Transaction) => <Typography.Text strong>{entry.direction === 'DEBIT' ? '−' : '+'}{entry.amount} {entry.currency}</Typography.Text> },
        { title: 'Description', dataIndex: 'description' },
        { title: 'Reference', dataIndex: 'operationId', render: (value: string) => <Typography.Text copyable={{ text: value }}>{value.slice(0, 8)}</Typography.Text> },
      ]} pagination={{ current: page + 1, pageSize: size, total: data?.totalElements ?? 0, showSizeChanger: true,
        pageSizeOptions: [10, 20, 50, 100], showTotal: total => `${total} transactions`,
        onChange: (next, nextSize) => { setPage(nextSize === size ? next - 1 : 0); setSize(nextSize); } }} />
  </>;
}

export default function AccountPanel() {
  const session = useAuth();
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [selected, setSelected] = useState<Account | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string>();
  async function load() {
    setLoading(true); setError(undefined);
    try { setAccounts((await request<Account[]>('accounts')).sort((a, b) => a.createdAt.localeCompare(b.createdAt) || a.id.localeCompare(b.id))); }
    catch (e) { setError(e instanceof Error ? e.message : 'Unable to load accounts'); }
    finally { setLoading(false); }
  }
  useEffect(() => { void load(); }, []);
  async function open() {
    setLoading(true); setError(undefined);
    try { await request('accounts', { currency: 'AZN' }); await load(); }
    catch (e) { setError(e instanceof Error ? e.message : 'Unable to open account'); }
    finally { setLoading(false); }
  }
  return <>
    {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
    <Card title="Current accounts" extra={<Space>
      {session.can('accounts:open') && <Button type="primary" disabled={loading} onClick={() => void open()}>Open AZN account</Button>}
      <Button icon={<ReloadOutlined />} disabled={loading} onClick={() => void load()}>Refresh</Button>
    </Space>}>
      <Table<Account> rowKey="id" loading={loading} dataSource={accounts} scroll={{ x: 750 }} columns={[
        { title: 'Account number', dataIndex: 'accountNumber', render: (value: string) => <Typography.Text copyable>{value}</Typography.Text> },
        { title: 'Balance', render: (_: unknown, entry: Account) => <Typography.Text strong>{entry.balance} {entry.currency}</Typography.Text> },
        { title: 'Status', dataIndex: 'status', render: (value: string) => <Tag color={value === 'ACTIVE' ? 'green' : 'default'}>{value}</Tag> },
        { title: 'Opened', dataIndex: 'createdAt', render: (value: string) => new Date(value).toLocaleDateString() },
        { title: 'Transactions', render: (_: unknown, entry: Account) => <Button onClick={() => setSelected(entry)}>View history</Button> },
      ]} pagination={{ pageSize: 10 }} locale={{ emptyText: 'No accounts yet' }} />
      <Typography.Text type="secondary">Showing up to 100 recent accounts. New accounts open with a zero balance.</Typography.Text>
    </Card>
    <Drawer title="Account history" open={selected !== null} onClose={() => setSelected(null)} size="large" destroyOnHidden>
      {selected && <AccountHistory key={selected.id} account={selected} />}
    </Drawer>
  </>;
}
