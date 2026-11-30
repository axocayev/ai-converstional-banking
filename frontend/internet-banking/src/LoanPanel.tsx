import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Card, Form, Input, InputNumber, Select, Space, Table, Tag, Typography } from 'antd';
import { request } from './api';

type Page<T> = { items: T[]; page: number; size: number; totalElements: number };
type Product = { id: string; name: string; annualInterestRate: string; minAmount: string; maxAmount: string; minTermMonths: number; maxTermMonths: number };
type Account = { id: string; accountNumber: string; currency: string; status: string };
type Application = { id: string; amount: string; termMonths: number; annualInterestRate: string; monthlyPayment: string; status: string; disbursementStatus: string; failureCode?: string; rejectionReason?: string; createdAt: string };
type Loan = { id: string; principal: string; remainingPrincipal: string; annualInterestRate: string; status: string; createdAt: string };
type Values = { productId: string; disbursementAccountId: string; amount: string; termMonths: number };

export default function LoanPanel() {
  const [form] = Form.useForm<Values>();
  const [products, setProducts] = useState<Product[]>([]);
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [applications, setApplications] = useState<Page<Application>>();
  const [loans, setLoans] = useState<Page<Loan>>();
  const [applicationPage, setApplicationPage] = useState(0);
  const [loanPage, setLoanPage] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string>();
  const [submitted, setSubmitted] = useState<string>();
  const submission = useRef<{ payload: string; key: string } | undefined>(undefined);
  async function load() {
    setLoading(true); setError(undefined);
    try {
      const [catalog, owned, history, active] = await Promise.all([
        request<Page<Product>>('loans/products?size=100'), request<Account[]>('accounts'),
        request<Page<Application>>(`loans/applications?page=${applicationPage}&size=10`), request<Page<Loan>>(`loans?page=${loanPage}&size=10`),
      ]);
      setProducts(catalog.items); setAccounts(owned.filter(a => a.status === 'ACTIVE' && a.currency === 'AZN')); setApplications(history); setLoans(active);
    } catch (e) { setError(e instanceof Error ? e.message : 'Unable to load loans'); }
    finally { setLoading(false); }
  }
  useEffect(() => { void load(); }, [applicationPage, loanPage]);
  async function submit(values: Values) {
    const body = { productId: values.productId, disbursementAccountId: values.disbursementAccountId, amount: values.amount, termMonths: values.termMonths };
    const payload = JSON.stringify(body);
    if (submission.current?.payload !== payload) submission.current = { payload, key: crypto.randomUUID() };
    setLoading(true); setError(undefined);
    try {
      const created = await request<Application>('loans/applications', body, 'POST', submission.current!.key);
      setSubmitted(created.id); await load();
    } catch (e) { setError(e instanceof Error ? e.message : 'Unable to submit application'); }
    finally { setLoading(false); }
  }
  return <Space direction="vertical" size="large" style={{ width: '100%' }}>
    {error && <Alert type="error" message={error} />}
    <Card title="Loan products" extra={<Button disabled={loading} onClick={() => void load()}>Refresh</Button>}>
      <Typography.Paragraph>AZN loans with fixed-rate estimates. Approval is simulated and does not include credit scoring.</Typography.Paragraph>
      <Table<Product> rowKey="id" dataSource={products} pagination={false} columns={[
        { title: 'Product', dataIndex: 'name' }, { title: 'Annual interest', render: (_: unknown, p: Product) => `${p.annualInterestRate}%` },
        { title: 'Amount range', render: (_: unknown, p: Product) => `${p.minAmount}–${p.maxAmount} AZN` },
        { title: 'Term', render: (_: unknown, p: Product) => `${p.minTermMonths}–${p.maxTermMonths} months` },
      ]} scroll={{ x: 650 }} />
    </Card>
    <Card title="Apply for a loan">
      {submitted && <Alert type="success" message="Application submitted" description="You can track the decision and disbursement in your application history." style={{ marginBottom: 16 }} />}
      <Form<Values> form={form} layout="vertical" onFinish={values => void submit(values)} disabled={loading || !!submitted}>
        <Form.Item name="productId" label="Loan product" rules={[{ required: true }]}><Select options={products.map(p => ({ value: p.id, label: p.name }))} /></Form.Item>
        <Form.Item name="disbursementAccountId" label="Receiving account" rules={[{ required: true }]}><Select options={accounts.map(a => ({ value: a.id, label: `${a.accountNumber} · AZN` }))} notFoundContent="Open an active AZN account first" /></Form.Item>
        <Form.Item name="amount" label="Amount (AZN)" rules={[{ required: true }, { pattern: /^\d{1,17}(\.\d{1,2})?$/, message: 'Use an amount with at most two decimal places' }]}><Input inputMode="decimal" /></Form.Item>
        <Form.Item name="termMonths" label="Term (months)" rules={[{ required: true }]}><InputNumber min={1} max={360} precision={0} /></Form.Item>
        <Button type="primary" htmlType="submit">Submit application</Button>
      </Form>
      {submitted && <Button style={{ marginTop: 12 }} onClick={() => { submission.current = undefined; setSubmitted(undefined); form.resetFields(); }}>Start another application</Button>}
      <Typography.Paragraph type="secondary" style={{ marginTop: 16 }}>Your application records the quoted rate and estimated monthly installment. Repayment and interest accrual are outside this demo.</Typography.Paragraph>
    </Card>
    <Card title="Application history">
      <Table<Application> rowKey="id" loading={loading} dataSource={applications?.items ?? []} scroll={{ x: 850 }} columns={[
        { title: 'Amount', render: (_: unknown, a: Application) => `${a.amount} AZN` }, { title: 'Months', dataIndex: 'termMonths' },
        { title: 'Quoted rate', render: (_: unknown, a: Application) => `${a.annualInterestRate}%` }, { title: 'Estimated monthly payment', render: (_: unknown, a: Application) => `${a.monthlyPayment} AZN` },
        { title: 'Decision', render: (_: unknown, a: Application) => <Space direction="vertical"><Tag>{a.status}</Tag>{a.rejectionReason && <Typography.Text>{a.rejectionReason}</Typography.Text>}</Space> },
        { title: 'Disbursement', render: (_: unknown, a: Application) => a.disbursementStatus === 'FAILED' ? 'Unable to disburse; contact the bank' : ({ NOT_STARTED: 'Awaiting decision', PENDING: 'Awaiting confirmation', COMPLETED: 'Completed' }[a.disbursementStatus] ?? a.disbursementStatus) },
        { title: 'Reference', render: (_: unknown, a: Application) => <Typography.Text copyable={{ text: a.id }}>{a.id.slice(0, 8)}</Typography.Text> },
        { title: 'Submitted', dataIndex: 'createdAt', render: (v: string) => new Date(v).toLocaleDateString() },
      ]} pagination={{ current: applicationPage + 1, pageSize: 10, total: applications?.totalElements ?? 0, showSizeChanger: false, onChange: p => setApplicationPage(p - 1) }} />
    </Card>
    <Card title="Your loans">
      <Table<Loan> rowKey="id" loading={loading} dataSource={loans?.items ?? []} scroll={{ x: 650 }} columns={[
        { title: 'Original principal', render: (_: unknown, l: Loan) => `${l.principal} AZN` },
        { title: 'Remaining principal', render: (_: unknown, l: Loan) => <Typography.Text strong>{l.remainingPrincipal} AZN</Typography.Text> },
        { title: 'Annual interest', render: (_: unknown, l: Loan) => `${l.annualInterestRate}%` }, { title: 'Status', dataIndex: 'status' },
      ]} pagination={{ current: loanPage + 1, pageSize: 10, total: loans?.totalElements ?? 0, showSizeChanger: false, onChange: p => setLoanPage(p - 1) }} />
    </Card>
  </Space>;
}
