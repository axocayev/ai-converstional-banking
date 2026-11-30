import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Card, Form, Input, Select, Space, Table, Tag, Typography } from 'antd';
import { request } from './api';
type Product = { id: string; name: string; annualInterestRate: string; minAmount: string; termMonths: number };
type Account = { id: string; accountNumber: string; currency: string; status: string; balance: string };
type Application = { id: string; amount: string; annualInterestRate: string; termMonths: number; expectedMaturityBalance: string; status: string; errorCode?: string; depositAccountId?: string; createdAt: string };
type Deposit = { id: string; principal: string; annualInterestRate: string; openingDate: string; maturityDate: string; expectedMaturityBalance: string; status: string };
type Values = { productId: string; sourceAccountId: string; amount: string };
export default function DepositPanel() {
 const [form] = Form.useForm<Values>();const [products,setProducts]=useState<Product[]>([]);const [accounts,setAccounts]=useState<Account[]>([]);const [applications,setApplications]=useState<Application[]>([]);const [deposits,setDeposits]=useState<Deposit[]>([]);
 const [loading,setLoading]=useState(false);const [error,setError]=useState<string>();const [submitted,setSubmitted]=useState<string>();const submission=useRef<{payload:string;key:string}|undefined>(undefined);
 async function load(){setLoading(true);setError(undefined);try{const [p,a,h,d]=await Promise.all([request<Product[]>('deposits/products'),request<Account[]>('accounts'),request<Application[]>('deposits/applications'),request<Deposit[]>('deposits')]);setProducts(p);setAccounts(a.filter(x=>x.status==='ACTIVE'&&x.currency==='AZN'));setApplications(h);setDeposits(d);}catch(e){setError(e instanceof Error?e.message:'Unable to load deposits');}finally{setLoading(false);}}
 useEffect(()=>{void load();},[]);
 async function open(values:Values){const product=products.find(p=>p.id===values.productId);if(!product)return;const body={...values,termMonths:product.termMonths};const payload=JSON.stringify(body);if(submission.current?.payload!==payload)submission.current={payload,key:crypto.randomUUID()};setLoading(true);setError(undefined);try{const created=await request<Application>('deposits/applications',body,'POST',submission.current!.key);setSubmitted(created.id);await load();}catch(e){setError(e instanceof Error?e.message:'Unable to open deposit');}finally{setLoading(false);}}
 return <Space direction="vertical" size="large" style={{width:'100%'}}>
  {error&&<Alert type="error" message={error}/>}
  <Card title="Deposit products" extra={<Button disabled={loading} onClick={()=>void load()}>Refresh</Button>}>
   <Typography.Paragraph>AZN fixed-term deposits. Expected maturity uses simple interest; no compounding or automatic rollover.</Typography.Paragraph>
   <Table<Product> rowKey="id" dataSource={products} pagination={false} columns={[{title:'Product',dataIndex:'name'},{title:'Annual rate',render:(_:unknown,p:Product)=>`${p.annualInterestRate}%`},{title:'Minimum',render:(_:unknown,p:Product)=>`${p.minAmount} AZN`},{title:'Term',render:(_:unknown,p:Product)=>`${p.termMonths} months`}]} />
  </Card>
  <Card title="Open a deposit">
   {submitted&&<Alert type="info" message="Application recorded" description="Funding is confirmed before your deposit becomes active. Check the status below." style={{marginBottom:16}}/>}
   <Form<Values> form={form} layout="vertical" onFinish={v=>void open(v)} disabled={loading||!!submitted}>
    <Form.Item name="productId" label="Deposit product" rules={[{required:true}]}><Select options={products.map(p=>({value:p.id,label:`${p.name} · ${p.termMonths} months`}))}/></Form.Item>
    <Form.Item name="sourceAccountId" label="Funding account" rules={[{required:true}]}><Select options={accounts.map(a=>({value:a.id,label:`${a.accountNumber} · ${a.balance} AZN`}))} notFoundContent="Open and fund an active AZN account first"/></Form.Item>
    <Form.Item name="amount" label="Amount (AZN)" rules={[{required:true},{pattern:/^\d{1,17}(\.\d{1,2})?$/,message:'Use an amount with at most two decimal places'}]}><Input inputMode="decimal"/></Form.Item>
    <Button type="primary" htmlType="submit">Open deposit</Button>
   </Form>
   {submitted&&<Button style={{marginTop:12}} onClick={()=>{submission.current=undefined;setSubmitted(undefined);form.resetFields();}}>Start another application</Button>}
   <Typography.Paragraph type="secondary" style={{marginTop:16}}>Funds move only after account-service confirms the current-account debit and deposit liability credit. Early withdrawal and real interest accrual are outside this demo.</Typography.Paragraph>
  </Card>
  <Card title="Application history"><Table<Application> rowKey="id" dataSource={applications} loading={loading} scroll={{x:700}} columns={[{title:'Amount',render:(_:unknown,a:Application)=>`${a.amount} AZN`},{title:'Rate',render:(_:unknown,a:Application)=>`${a.annualInterestRate}%`},{title:'Expected maturity',render:(_:unknown,a:Application)=>`${a.expectedMaturityBalance} AZN`},{title:'Status',render:(_:unknown,a:Application)=><Space><Tag>{a.status}</Tag>{a.errorCode}</Space>},{title:'Reference',render:(_:unknown,a:Application)=><Typography.Text copyable={{text:a.id}}>{a.id.slice(0,8)}</Typography.Text>}]} pagination={{pageSize:10}}/></Card>
  <Card title="Your deposits"><Table<Deposit> rowKey="id" dataSource={deposits} loading={loading} scroll={{x:700}} columns={[{title:'Principal',render:(_:unknown,d:Deposit)=>`${d.principal} AZN`},{title:'Rate',render:(_:unknown,d:Deposit)=>`${d.annualInterestRate}%`},{title:'Opened',dataIndex:'openingDate'},{title:'Matures',dataIndex:'maturityDate'},{title:'Expected maturity',render:(_:unknown,d:Deposit)=>`${d.expectedMaturityBalance} AZN`},{title:'Status',dataIndex:'status'}]} pagination={{pageSize:10}}/></Card>
 </Space>;
}
