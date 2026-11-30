import { useState } from 'react';
import { Alert, Button, Select, Space, Tag } from 'antd';
import { request } from './api';
export type Verification = { status: string; code: string; attempts: number };
type Reason = 'NOT_RELEVANT' | 'INCORRECT' | 'INCOMPLETE' | 'OTHER';
export default function AnswerFeedback({ messageId, verification, initialHelpful }: { messageId: string; verification: Verification; initialHelpful?: boolean | null }) {
  const [vote, setVote] = useState(initialHelpful);
  const [reason, setReason] = useState<Reason>();
  const [choosing, setChoosing] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  async function save(helpful: boolean, selected?: Reason) {
    if (pending) return; setPending(true); setError('');
    try { await request(`ai/messages/${messageId}/feedback`, { helpful, reason: helpful ? null : selected }, 'PUT'); setVote(helpful); setChoosing(false); }
    catch { setError('Feedback could not be saved. Please try again.'); }
    finally { setPending(false); }
  }
  return <div aria-label="Document answer feedback">
    {verification.status === 'VERIFIED' && <Tag color="green">Checked against source</Tag>}
    <Space wrap>
      <Button size="small" aria-pressed={vote === true} disabled={pending} onClick={() => void save(true)}>Helpful</Button>
      <Button size="small" aria-pressed={vote === false} disabled={pending} onClick={() => setChoosing(!choosing)}>Not helpful</Button>
      {vote !== undefined && vote !== null && <span role="status">Feedback saved</span>}
    </Space>
    {choosing && <Space wrap style={{ marginTop: 8 }}>
      <Select aria-label="Feedback reason" value={reason} disabled={pending} placeholder="What should improve?" style={{ minWidth: 200 }} onChange={setReason} options={[
        { value: 'NOT_RELEVANT', label: 'Wrong passage' }, { value: 'INCORRECT', label: 'Information is incorrect' }, { value: 'INCOMPLETE', label: 'Answer is incomplete' }, { value: 'OTHER', label: 'Other' },
      ]} />
      <Button size="small" loading={pending} disabled={!reason} onClick={() => reason && void save(false, reason)}>Send feedback</Button>
      <Button size="small" disabled={pending} onClick={() => setChoosing(false)}>Cancel</Button>
    </Space>}
    {error && <Alert role="alert" type="error" message={error} style={{ marginTop: 8 }} />}
  </div>;
}
