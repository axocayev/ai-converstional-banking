import { useState } from 'react';
import { Avatar, Button, Drawer, Layout, Menu, Space, Tag, Typography } from 'antd';
import { BankOutlined, CreditCardOutlined, DashboardOutlined, DollarOutlined, MenuOutlined, SwapOutlined, UserOutlined, WalletOutlined } from '@ant-design/icons';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from './AuthContext';
import { Logout } from './SessionPages';
import AiAssistant from './AiAssistant';
import type { Permission } from './auth';
const nav:{path:string;label:string;icon:React.ReactNode;permission?:Permission}[]=[
 {path:'/banking',label:'Overview',icon:<DashboardOutlined/>},{path:'/banking/accounts',label:'My accounts',icon:<WalletOutlined/>,permission:'accounts:read'},
 {path:'/banking/transfers',label:'Transfers',icon:<SwapOutlined/>,permission:'transfers:create'}, {path:'/banking/cards',label:'Cards',icon:<CreditCardOutlined/>,permission:'cards:order'},
 {path:'/banking/loans',label:'Loans',icon:<DollarOutlined/>,permission:'loans:apply'}, {path:'/banking/deposits',label:'Deposits',icon:<BankOutlined/>,permission:'deposits:open'},
 {path:'/banking/profile',label:'Profile',icon:<UserOutlined/>}];
export default function App(){const session=useAuth();const location=useLocation();const navigate=useNavigate();const [drawer,setDrawer]=useState(false);const items=nav.filter(n=>!n.permission||session.can(n.permission));const selected=[...items].reverse().find(n=>location.pathname===n.path||location.pathname.startsWith(n.path+'/'))?.path;
 const menu=<Menu mode="inline" selectedKeys={selected?[selected]:[]} items={items.map(n=>({key:n.path,icon:n.icon,label:n.label}))} onClick={({key})=>{navigate(key);setDrawer(false)}}/>;
 return <Layout className="bank-shell"><Layout.Sider className="bank-sidebar" width={232} theme="light" breakpoint="lg" collapsedWidth={0} trigger={null}><Link className="brand" to="/banking"><BankOutlined/> MiniBank <Tag color="blue">Demo</Tag></Link>{menu}<div className="sidebar-foot"><Typography.Text type="secondary">Secure internet banking</Typography.Text></div></Layout.Sider>
 <Layout className="bank-main-layout"><Layout.Header className="bank-header"><Button className="mobile-menu" icon={<MenuOutlined/>} aria-label="Open navigation" onClick={()=>setDrawer(true)}/><div className="header-title">{items.find(n=>n.path===selected)?.label??'MiniBank'}</div><Space><Avatar icon={<UserOutlined/>}/><span className="header-user">{session.user?.username}</span><Logout/></Space></Layout.Header><Layout.Content className="bank-content"><Outlet/></Layout.Content></Layout>
 <aside className="bank-ai-panel" aria-label="AI banking assistant"><AiAssistant/></aside>
 <Drawer title="MiniBank" placement="left" open={drawer} onClose={()=>setDrawer(false)} className="mobile-drawer">{menu}</Drawer><nav className="mobile-bottom" aria-label="Main navigation">{items.slice(0,5).map(n=><Link key={n.path} to={n.path} className={selected===n.path?'active':''}>{n.icon}<span>{n.label}</span></Link>)}</nav></Layout>;
}
