import { useState } from 'react';
import { Alert, Button, Drawer, List, Popconfirm, Space, Spin, Switch, Typography } from 'antd';
import { request } from './api';

type Options = { shortTerm: boolean; longTerm: boolean; semantic: boolean; episodic: boolean };
export type Memory = {
  options: Options;
  facts: { id: string; text: string }[];
  episodes: { sessionId: string; topics: string[]; updatedAt: string }[];
  preferredAccountSaved: boolean;
};
const kinds: { key: keyof Options; title: string; help: string }[] = [
  { key: 'shortTerm', title: 'Short-term', help: 'Uses your last few messages to understand follow-up questions.' },
  { key: 'longTerm', title: 'Long-term', help: 'Starts new conversations with your last used account and language.' },
  { key: 'semantic', title: 'Semantic', help: 'Keeps facts you ask it to remember and finds them by meaning.' },
  { key: 'episodic', title: 'Episodic', help: 'Keeps the topics and dates of past conversations.' },
];
const topicNames: Record<string, string> = { ACCOUNT: 'Accounts', TRANSFER: 'Transfers', LOAN: 'Loans', DEPOSIT: 'Deposits', KNOWLEDGE: 'Bank documents' };

export function MemoryContent({ memory, pending, onToggle, onForget, onClear }: {
  memory: Memory; pending: boolean; onToggle: (options: Options) => void; onForget: (id: string) => void; onClear: () => void;
}) {
  const empty = !memory.facts.length && !memory.episodes.length && !memory.preferredAccountSaved;
  return <>
    <List dataSource={kinds} renderItem={({ key, title, help }) => <List.Item extra={
      <Switch aria-label={`${title} memory`} checked={memory.options[key]} disabled={pending} onChange={on => onToggle({ ...memory.options, [key]: on })} />
    }><List.Item.Meta title={title} description={help} /></List.Item>} />
    <Typography.Title level={5}>Saved facts</Typography.Title>
    <List size="small" locale={{ emptyText: 'Say “Remember that …” in chat to save a fact.' }} dataSource={memory.facts} renderItem={fact =>
      <List.Item extra={<Button size="small" type="text" danger disabled={pending} aria-label={`Delete: ${fact.text}`} onClick={() => onForget(fact.id)}>Delete</Button>}>{fact.text}</List.Item>} />
    <Typography.Title level={5}>Past conversations</Typography.Title>
    <List size="small" locale={{ emptyText: 'Nothing saved yet.' }} dataSource={memory.episodes} renderItem={episode =>
      <List.Item>{new Date(episode.updatedAt).toLocaleDateString()} · {episode.topics.map(topic => topicNames[topic] ?? topic).join(', ')}</List.Item>} />
    <Space direction="vertical" style={{ marginTop: 16 }}>
      <Popconfirm title="Clear all saved memory?" okText="Clear" onConfirm={onClear}><Button danger disabled={pending || empty}>Clear all memory</Button></Popconfirm>
      <Typography.Text type="secondary">Clearing memory does not delete your chat history.</Typography.Text>
    </Space>
  </>;
}

export default function MemoryPanel() {
  const [open, setOpen] = useState(false);
  const [memory, setMemory] = useState<Memory>();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  async function run(change?: () => Promise<unknown>) {
    setPending(true); setError('');
    try { await change?.(); setMemory(await request<Memory>('ai/memory')); }
    catch { setError(change ? 'The change could not be saved. Please try again.' : 'Memory could not be loaded. Please try again.'); }
    finally { setPending(false); }
  }
  return <>
    <Button onClick={() => { setOpen(true); void run(); }}>Memory</Button>
    <Drawer title="Assistant memory" open={open} onClose={() => setOpen(false)}>
      {error && <Alert role="alert" type="error" message={error} style={{ marginBottom: 12 }} />}
      {memory ? <MemoryContent memory={memory} pending={pending}
        onToggle={options => void run(() => request('ai/memory/options', options, 'PUT'))}
        onForget={id => void run(() => request(`ai/memory/facts/${id}`, undefined, 'DELETE'))}
        onClear={() => void run(() => request('ai/memory', undefined, 'DELETE'))} /> : pending && <Spin />}
    </Drawer>
  </>;
}
