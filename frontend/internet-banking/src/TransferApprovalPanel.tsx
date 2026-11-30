import { useEffect, useRef, useState } from 'react';
import { Alert, Button, Card, Descriptions, Space, Tag } from 'antd';
import { request, ApiError } from './api';
import { useQueryClient } from '@tanstack/react-query';
import { keys } from './query';

export type TransferAction = {
 actionId:string; source:string; destination:string; amount:string; currency:string; reference:string;
 expiresAt:string; status:string; transferId:string|null; operationId:string|null; receiptReference:string|null; failureCode:string|null;
};
export const transferApprovals = {
 list: (session:string) => request<TransferAction[]>(`ai/sessions/${session}/transfers`),
 get: (id:string) => request<TransferAction>(`ai/transfers/${id}`),
 confirm: (id:string) => request<TransferAction>(`ai/transfers/${id}/confirm`, {confirmed:true}, 'POST'),
 cancel: (id:string) => request<TransferAction>(`ai/transfers/${id}/cancel`, {}, 'POST'),
 refresh: async (id:string,session:string):Promise<TransferAction[]> => {
  await transferApprovals.get(id);
  return transferApprovals.list(session);
 },
};

export default function TransferApprovalPanel({sessionId,revision,onContentChange}:{sessionId?:string;revision:number;onContentChange?:()=>void}) {
 const queryClient=useQueryClient();
 const [closed,setClosed]=useState<Set<string>>(()=>new Set());
 const [actions,setActions]=useState<TransferAction[]>([]);const [busy,setBusy]=useState<string>();const [error,setError]=useState('');
 const inFlight=useRef(false);const generation=useRef(0);
 useEffect(()=>{onContentChange?.();},[actions,closed,busy,error,onContentChange]);
 useEffect(()=>{const current=++generation.current;setActions([]);setError('');if(!sessionId)return;
  void transferApprovals.list(sessionId).then(rows=>{if(generation.current===current)setActions(rows);}).catch(()=>{if(generation.current===current)setError('Transfer approvals could not be loaded. Refresh before confirming.');});
  return()=>{generation.current++;};
 },[sessionId,revision]);
 // Polling reads receipts only. It never confirms or retries a posting.
 useEffect(()=>{if(busy||!actions.some(a=>['PREPARED','PROCESSING','UNKNOWN'].includes(a.status)))return;let active=true;
  const timer=setInterval(()=>{void Promise.all(actions.filter(a=>['PREPARED','PROCESSING','UNKNOWN'].includes(a.status)).map(a=>transferApprovals.get(a.actionId))).then(rows=>{if(active)setActions(previous=>previous.map(a=>rows.find(row=>row.actionId===a.actionId)??a));}).catch(()=>{});},4000);
  return()=>{active=false;clearInterval(timer);};
 },[actions,busy]);
 async function reload(){if(!sessionId)return;const current=generation.current;try{const rows=await transferApprovals.list(sessionId);if(generation.current===current){setActions(rows);setError('');}}catch{/* Keep the saved error until an authoritative read succeeds. */}}
 async function act(action:TransferAction,kind:'confirm'|'cancel'|'get') {
  if(inFlight.current)return;inFlight.current=true;setBusy(action.actionId);setError('');const current=generation.current;
  if(kind==='confirm')setActions(rows=>rows.map(row=>row.actionId===action.actionId?{...row,status:'PROCESSING'}:row));
  try{
   if(kind==='get'&&sessionId){
    const rows=await transferApprovals.refresh(action.actionId,sessionId);
    if(generation.current===current)setActions(rows);
    await Promise.all([
     queryClient.invalidateQueries({queryKey:keys.transfers,refetchType:'all'}),
     queryClient.invalidateQueries({queryKey:['transfer'],refetchType:'all'}),
     queryClient.invalidateQueries({queryKey:keys.accounts,refetchType:'all'}),
    ]);
   }else{
    const result=await transferApprovals[kind](action.actionId);
    if(generation.current===current)setActions(rows=>rows.map(row=>row.actionId===result.actionId?result:row));
   }
  }
  catch(e){if(generation.current===current){if(kind==='confirm')setActions(rows=>rows.map(row=>row.actionId===action.actionId?{...row,status:'UNKNOWN'}:row));setError(kind==='get'?'Transfers could not be refreshed. Please try Check status again.':e instanceof ApiError&&e.code==='ADDITIONAL_AUTHENTICATION_REQUIRED'?'Additional bank authentication is required. Complete it and confirm this same action again.':'The action could not be confirmed. Its outcome may be unknown. Check this saved action; do not create another transfer.');}}
  finally{inFlight.current=false;setBusy(undefined);}
 }
 if(!actions.length&&!error)return null;
 return <Space direction="vertical" className="ai-transfer-chat" style={{width:'100%'}} aria-label="Transfer approvals">
  {error&&<Alert type="warning" showIcon message={error} action={sessionId?<Button disabled={!!busy} onClick={()=>void reload()}>Reload actions</Button>:undefined}/>}
  {[...actions].reverse().filter(action=>!closed.has(action.actionId)).map(action=><div key={action.actionId} className="ai-message-row ai-message-assistant"><div className="ai-message-bubble ai-transfer-bubble"><Tag>Assistant</Tag><Card size="small" title="Transfer preview and receipt" extra={<Space><Tag>{action.status}</Tag><Button type="text" size="small" disabled={!!busy} aria-label="Close transfer preview and receipt" title="Hide this card without cancelling the transfer" onClick={()=>setClosed(previous=>new Set([...previous,action.actionId]))}>Close</Button></Space>}>
   <Descriptions column={1} size="small" items={[
    {key:'source',label:'From',children:action.source},{key:'destination',label:'To',children:action.destination},
    {key:'amount',label:'Amount',children:<strong>{action.amount} {action.currency}</strong>},
    ...(action.reference?[{key:'reference',label:'Your note',children:action.reference}]:[]),
    {key:'expiry',label:'Confirm before',children:new Date(action.expiresAt).toLocaleString()},
    ...(action.transferId?[{key:'transfer',label:'Transfer ID',children:action.transferId}]:[]),
    ...(action.operationId?[{key:'operation',label:'Operation ID',children:action.operationId}]:[]),
    ...(action.receiptReference?[{key:'receipt',label:'Bank reference',children:action.receiptReference}]:[]),
    ...(action.failureCode?[{key:'failure',label:action.status==='FAILED'?'Bank rejection':'Bank status detail',children:action.failureCode}]:[]),
   ]}/>
   {['PROCESSING','UNKNOWN'].includes(action.status)&&<Alert type="info" message="The bank has not confirmed a final outcome. Check this action; do not create a replacement transfer."/>}
   {action.status==='PREPARED'&&<Alert type="info" message="No funds have moved. Confirming authorizes the exact transfer shown above."/>}
   <Space wrap style={{marginTop:12}}>
    {action.status==='PREPARED'&&<><Button type="primary" disabled={!!busy||Date.parse(action.expiresAt)<=Date.now()} loading={busy===action.actionId} onClick={()=>void act(action,'confirm')}>Confirm transfer of {action.amount} {action.currency}</Button><Button disabled={!!busy} onClick={()=>void act(action,'cancel')}>Cancel transfer</Button></>}
    {['PROCESSING','UNKNOWN'].includes(action.status)&&<Button disabled={!!busy} onClick={()=>void act(action,'confirm')}>Resume confirmed transfer</Button>}
    <Button disabled={!!busy} onClick={()=>void act(action,'get')}>Check status</Button>
   </Space>
  </Card></div></div>)}
  {actions.some(action=>closed.has(action.actionId))&&<Button type="link" onClick={()=>setClosed(new Set())}>Show closed transfer cards</Button>}
 </Space>;
}
