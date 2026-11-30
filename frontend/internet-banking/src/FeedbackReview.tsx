import { useQuery } from '@tanstack/react-query';
import { Button, Card, Table, Typography } from 'antd';
import { request } from './api';
import { LoadError, Loading, NoData } from './PageParts';
type Summary = { verificationStatus: string; verificationCode: string; attempts: number; helpful: boolean | null; reason: string | null; documentId: string | null; documentVersion: number | null; clause: string | null; count: number };
const reasons: Record<string, string> = { NOT_RELEVANT: 'Wrong passage', INCORRECT: 'Information is incorrect', INCOMPLETE: 'Incomplete answer', OTHER: 'Other' };
export default function FeedbackReview({ titles }: { titles: Record<string, string> }) {
  const query = useQuery({ queryKey: ['admin-answer-feedback'], queryFn: () => request<Summary[]>('ai/feedback/summary') });
  return <Card title="Answer feedback" className="section-row" extra={<Button loading={query.isFetching} onClick={() => void query.refetch()}>Refresh feedback</Button>}>
    <Typography.Paragraph type="secondary">Last 30 days, up to 100 groups. Review negative feedback, check the cited document and add a regression question before publishing a correction. Votes do not change documents automatically.</Typography.Paragraph>
    {query.isPending ? <Loading /> : query.isError ? <LoadError error={query.error} retry={() => void query.refetch()} /> : !query.data.length ? <NoData title="No document answer feedback yet" /> : <Table<Summary> rowKey={row => [row.verificationStatus, row.verificationCode, row.attempts, row.helpful, row.reason, row.documentId, row.documentVersion, row.clause].join(':')} dataSource={query.data} scroll={{ x: 800 }} pagination={{ pageSize: 10 }} columns={[
      { title: 'Feedback', render: (_, row) => row.helpful === null ? 'Not rated' : row.helpful ? 'Helpful' : reasons[row.reason ?? 'OTHER'] },
      { title: 'Verification', render: (_, row) => row.verificationStatus === 'VERIFIED' ? 'Checked against source' : row.verificationStatus === 'NEEDS_CLARIFICATION' ? 'Clarification needed' : 'Unavailable or denied' },
      { title: 'Document', render: (_, row) => row.documentId ? <><strong>{titles[row.documentId] ?? 'Document'}</strong><div><Typography.Text copyable>{row.documentId}</Typography.Text></div><div>Version {row.documentVersion}{row.clause ? ` · Clause ${row.clause}` : ''}</div></> : 'No verified source' },
      { title: 'Answers', dataIndex: 'count' },
    ]} />}
  </Card>;
}
