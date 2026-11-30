import { Alert, Button, Empty, Result, Skeleton, Space, Typography } from 'antd';
import { Link } from 'react-router-dom';
export function PageTitle({title,subtitle,extra}:{title:string;subtitle?:React.ReactNode;extra?:React.ReactNode}){return <div className="page-title"><div><Typography.Title level={2}>{title}</Typography.Title>{subtitle&&<Typography.Paragraph type="secondary">{subtitle}</Typography.Paragraph>}</div>{extra}</div>}
export function Loading(){return <Skeleton active paragraph={{rows:5}}/>}
export function LoadError({error,retry}:{error:unknown;retry?:()=>void}){return <Alert role="alert" type="error" showIcon message="We could not load this information" description={<Space direction="vertical">{error instanceof Error?error.message:'Please try again.'}{retry&&<Button onClick={retry}>Try again</Button>}</Space>}/>}
export function NoData({title,description}:{title:string;description?:string}){return <Empty description={<><strong>{title}</strong>{description&&<div>{description}</div>}</>}/>}
export function NotFound(){return <Result status="404" title="Page not found" subTitle="Check the address or return to your overview." extra={<Link to="/banking"><Button type="primary">Go to overview</Button></Link>}/>}
export function ErrorPage(){return <Result status="500" title="Something went wrong" subTitle="Please try reloading this page." extra={<Button type="primary" onClick={()=>location.reload()}>Reload</Button>}/>}
export function StatusTag({status}:{status:string}){return <span className={`status-pill status-${status.toLowerCase()}`}>{status.replaceAll('_',' ')}</span>}
