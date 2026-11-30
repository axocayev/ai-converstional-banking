import { createRoot } from 'react-dom/client';
import { lazy, Suspense } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { ConfigProvider } from 'antd';
import { QueryClientProvider } from '@tanstack/react-query';
import 'antd/dist/reset.css';
import './style.css';
import App from './App';
const Dashboard=lazy(()=>import('./Dashboard'));
import { AccountsPage, AccountDetails } from './AccountsPage';
const TransfersPage=lazy(()=>import('./TransfersPage'));
const CardsPage=lazy(()=>import('./CardsPage'));
const LoansPage=lazy(()=>import('./LoansPage'));
const DepositsPage=lazy(()=>import('./DepositsPage'));
const ProfilePage=lazy(()=>import('./ProfilePage'));
import { queryClient } from './query';
import { AuthProvider, useAuth } from './AuthContext';
import ProtectedRoute from './ProtectedRoute';
import { Login, SessionPage } from './SessionPages';
import { NotFound, ErrorPage, Loading } from './PageParts';
import StaffWorkspace from './StaffWorkspace';
function Landing(){const session=useAuth();if(session.hasRole('CUSTOMER'))return <Navigate to="/banking" replace/>;if(session.hasRole('BANK_OPERATOR'))return <Navigate to="/operator" replace/>;return <Navigate to="/admin" replace/>}
const theme={token:{colorPrimary:'#1464b4',colorInfo:'#1464b4',colorSuccess:'#138262',colorText:'#142a46',colorBgLayout:'#f3f6fb',borderRadius:10,fontFamily:'Inter, system-ui, sans-serif'}};
createRoot(document.getElementById('root')!).render(<ConfigProvider theme={theme}><QueryClientProvider client={queryClient}><BrowserRouter><AuthProvider><Suspense fallback={<Loading/>}><Routes>
<Route path="/login" element={<Login/>}/><Route path="/401" element={<SessionPage kind="401"/>}/><Route path="/403" element={<SessionPage kind="403"/>}/><Route path="/session-expired" element={<SessionPage kind="expired"/>}/><Route path="/error" element={<ErrorPage/>}/><Route path="/" element={<ProtectedRoute><Landing/></ProtectedRoute>}/>
<Route path="/banking" element={<ProtectedRoute role="CUSTOMER"><App/></ProtectedRoute>}><Route index element={<Dashboard/>}/><Route path="accounts" element={<ProtectedRoute permission="accounts:read"><AccountsPage/></ProtectedRoute>}/><Route path="accounts/:id" element={<ProtectedRoute permission="accounts:read"><AccountDetails/></ProtectedRoute>}/><Route path="transfers" element={<ProtectedRoute permission="transfers:create"><TransfersPage/></ProtectedRoute>}/><Route path="cards" element={<ProtectedRoute permission="cards:order"><CardsPage/></ProtectedRoute>}/><Route path="loans" element={<ProtectedRoute permission="loans:apply"><LoansPage/></ProtectedRoute>}/><Route path="deposits" element={<ProtectedRoute permission="deposits:open"><DepositsPage/></ProtectedRoute>}/><Route path="ai-assistant" element={<Navigate to="/banking" replace/>}/><Route path="profile" element={<ProfilePage/>}/></Route>
<Route path="/operator" element={<ProtectedRoute role="BANK_OPERATOR" anyPermissions={['applications:review','loans:approve']}><StaffWorkspace/></ProtectedRoute>}/><Route path="/admin" element={<ProtectedRoute role="ADMIN"><StaffWorkspace admin/></ProtectedRoute>}/><Route path="*" element={<NotFound/>}/>
</Routes></Suspense></AuthProvider></BrowserRouter></QueryClientProvider></ConfigProvider>);
