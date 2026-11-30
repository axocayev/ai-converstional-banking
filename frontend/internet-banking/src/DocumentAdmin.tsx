import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Card, Form, Input, Modal, Select, Space, Table, Tag, Typography } from 'antd';
import { useAuth } from './AuthContext';
import FeedbackReview from './FeedbackReview';
import { permissions } from './auth';
import { ApiError, request } from './api';
import { documentFileError, uploadDocument, type BankDocument, type DocumentMetadata } from './knowledge';
import { LoadError, Loading, NoData, PageTitle } from './PageParts';

type Operation = { kind: 'upload'; metadata: DocumentMetadata; file: File; replacement?: BankDocument } | { kind: 'reindex' | 'delete'; document: BankDocument };
const classifications = [
  { value: 'PUBLIC', label: 'Public — authenticated readers' },
  { value: 'CUSTOMER', label: 'Customer — customers and admins' },
  { value: 'STAFF', label: 'Staff — operators and admins' },
  { value: 'RESTRICTED', label: 'Restricted — admins only' },
];
function DocumentManager() {
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState<BankDocument | null | undefined>();
  const [confirmation, setConfirmation] = useState<{ kind: 'reindex' | 'delete'; document: BankDocument } | null>(null);
  const [history, setHistory] = useState<BankDocument | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [notice, setNotice] = useState('');
  const [form] = Form.useForm<DocumentMetadata>();
  const documents = useQuery({ queryKey: ['admin-documents'], queryFn: () => request<BankDocument[]>('knowledge/documents') });
  const versions = useQuery({ queryKey: ['admin-document-versions', history?.documentId], queryFn: () => request<BankDocument[]>(`knowledge/documents/${history!.documentId}/versions`), enabled: !!history });
  const mutation = useMutation<BankDocument | void, Error, Operation>({
    retry: false,
    mutationFn: (operation: Operation) => {
      if (operation.kind === 'upload') return uploadDocument(operation.metadata, operation.file, operation.replacement);
      const path = `knowledge/documents/${operation.document.documentId}`;
      return operation.kind === 'delete' ? request<void>(path, undefined, 'DELETE') : request<BankDocument>(`${path}/reindex`, { expectedVersion: operation.document.version }, 'POST');
    },
    onSuccess: (_, operation) => {
      setNotice(operation.kind === 'delete' ? 'Document and all its versions deleted.' : operation.kind === 'reindex' ? 'Reindexing completed. A new version is published.' : 'Document scanned, indexed and published.');
      setEditing(undefined); setConfirmation(null); setFile(null);
      if (operation.kind === 'delete') setHistory(null);
      void queryClient.invalidateQueries({ queryKey: ['admin-documents'] });
      void queryClient.invalidateQueries({ queryKey: ['admin-document-versions'] });
    },
    onError: () => { void queryClient.invalidateQueries({ queryKey: ['admin-documents'] }); },
  });
  function openUpload(document: BankDocument | null) {
    mutation.reset(); setNotice(''); setEditing(document); setFile(null); setFileError(null); form.resetFields();
    form.setFieldsValue(document ? { title: document.title, classification: document.classification, effectiveDate: document.effectiveDate, requiredPermissions: document.requiredPermissions } : { classification: 'CUSTOMER', requiredPermissions: [] });
  }
  const error = mutation.isError ? mutation.error instanceof ApiError ? mutation.error.message : 'The response was not received. Refresh documents before retrying; the server may have published the change.' : '';
  return <>
    <PageTitle title="Bank documents" subtitle="Upload and manage the documents used by the AI assistant." extra={<Button type="primary" disabled={mutation.isPending} onClick={() => openUpload(null)}>Upload document</Button>} />
    {notice && <Alert type="success" showIcon message={notice} className="inline-alert" />}
    {error && <Alert role="alert" type="error" showIcon message={error} className="inline-alert" />}
    <Card title="Document library" extra={<Button loading={documents.isFetching} onClick={() => void documents.refetch()}>Refresh documents</Button>}>
      <Typography.Paragraph type="secondary">PDF, DOCX, TXT or Markdown, up to 5 MiB. Each upload must pass malware scanning before publication. Showing the latest 100 documents.</Typography.Paragraph>
      {documents.isPending ? <Loading /> : documents.isError ? <LoadError error={documents.error} retry={() => void documents.refetch()} /> : !documents.data.length ? <NoData title="No bank documents yet" description="Upload a document to make it available to authorized readers." /> : <Table<BankDocument> rowKey="documentId" dataSource={documents.data} pagination={{ pageSize: 10 }} scroll={{ x: 1000 }} columns={[
        { title: 'Title', dataIndex: 'title', render: (title: string, document) => <><strong>{title}</strong><div><Typography.Text type="secondary">Version {document.version} · {document.chunks} chunks</Typography.Text></div></> },
        { title: 'Access', render: (_, document) => <><Tag>{document.classification}</Tag><div>{document.requiredPermissions.join(', ') || 'No additional permissions'}</div></> },
        { title: 'Effective date', dataIndex: 'effectiveDate' },
        { title: 'Actions', render: (_, document) => <Space wrap>
          <Button disabled={mutation.isPending} onClick={() => openUpload(document)}>Replace</Button>
          <Button disabled={mutation.isPending} onClick={() => { mutation.reset(); setConfirmation({ kind: 'reindex', document }); }}>Reindex</Button>
          <Button onClick={() => setHistory(document)}>Versions</Button>
          <Button danger disabled={mutation.isPending} onClick={() => { mutation.reset(); setConfirmation({ kind: 'delete', document }); }}>Delete</Button>
        </Space> },
      ]} />}
    </Card>
    <FeedbackReview titles={Object.fromEntries((documents.data ?? []).map(document => [document.documentId, document.title]))} />
    <Modal title={editing ? 'Replace bank document' : 'Upload bank document'} open={editing !== undefined} footer={null} onCancel={() => { if (!mutation.isPending) setEditing(undefined); }} closable={!mutation.isPending} maskClosable={!mutation.isPending} keyboard={!mutation.isPending} destroyOnHidden>
      {editing && <Typography.Paragraph>Replacing version {editing.version} of <strong>{editing.title}</strong>. The current version remains available until the replacement is ready.</Typography.Paragraph>}
      <Form form={form} layout="vertical" disabled={mutation.isPending} onFinish={metadata => { if (!file) { setFileError('Choose a file to upload.'); return; } const invalid = documentFileError(file); if (invalid) { setFileError(invalid); return; } mutation.mutate({ kind: 'upload', metadata: { ...metadata, title: metadata.title.trim() }, file, replacement: editing ?? undefined }); }}>
        <Form.Item name="title" label="Document title" rules={[{ required: true, whitespace: true, max: 200 }]}><Input aria-label="Document title" maxLength={200} /></Form.Item>
        <Form.Item name="classification" label="Access classification" rules={[{ required: true }]}><Select aria-label="Access classification" options={classifications} /></Form.Item>
        <Form.Item name="effectiveDate" label="Effective date" rules={[{ required: true }]} extra="Future-dated documents become searchable on their effective date."><Input type="date" aria-label="Effective date" /></Form.Item>
        <Form.Item name="requiredPermissions" label="Additional required permissions" extra="Readers must hold every selected permission. Classification rules also apply."><Select mode="multiple" aria-label="Additional required permissions" maxCount={12} options={permissions.map(permission => ({ value: permission, label: permission }))} /></Form.Item>
        <Form.Item label={<label htmlFor="bank-document-file">Document file</label>} required validateStatus={fileError ? 'error' : undefined} help={fileError ?? 'PDF, DOCX, TXT or Markdown · Maximum 5 MiB'}>
          <input id="bank-document-file" key={editing?.documentId ?? 'new'} aria-label="Document file" type="file" accept=".pdf,.docx,.txt,.md,.markdown" disabled={mutation.isPending} onChange={event => { const selected = event.target.files?.[0] ?? null; setFile(selected); setFileError(selected ? documentFileError(selected) : null); }} />
        </Form.Item>
        {mutation.isPending && <Alert role="status" type="info" showIcon message="Scanning and indexing your document. This may take a few minutes." className="inline-alert" />}
        {error && <Alert role="alert" type="error" message={error} className="inline-alert" />}
        <Space><Button type="primary" htmlType="submit" loading={mutation.isPending} disabled={!!fileError}>{editing ? 'Publish replacement' : 'Upload and publish'}</Button><Button disabled={mutation.isPending} onClick={() => setEditing(undefined)}>Cancel</Button></Space>
      </Form>
    </Modal>
    <Modal title={confirmation?.kind === 'delete' ? 'Delete bank document?' : 'Reindex bank document?'} open={!!confirmation} confirmLoading={mutation.isPending} okText={confirmation?.kind === 'delete' ? 'Delete document' : 'Reindex document'} okButtonProps={{ danger: confirmation?.kind === 'delete' }} cancelButtonProps={{ disabled: mutation.isPending }} closable={!mutation.isPending} maskClosable={!mutation.isPending} onCancel={() => { if (!mutation.isPending) setConfirmation(null); }} onOk={() => { if (confirmation && !mutation.isPending) mutation.mutate(confirmation); }}>
      <Typography.Paragraph><strong>{confirmation?.document.title}</strong> · Version {confirmation?.document.version}</Typography.Paragraph>
      <Typography.Paragraph>{confirmation?.kind === 'delete' ? 'This removes every version and makes the document unavailable to the assistant. This cannot be undone.' : 'This builds a new version using the current embedding model. The existing version remains searchable until publication succeeds.'}</Typography.Paragraph>
      {error && <Alert role="alert" type="error" message={error} />}
    </Modal>
    <Modal title={`Document versions${history ? ` — ${history.title}` : ''}`} open={!!history} onCancel={() => setHistory(null)} footer={<Button onClick={() => setHistory(null)}>Close</Button>} width={950} destroyOnHidden>
      {versions.isPending ? <Loading /> : versions.isError ? <LoadError error={versions.error} retry={() => void versions.refetch()} /> : <Table<BankDocument> rowKey="version" dataSource={versions.data} scroll={{ x: 800 }} pagination={{ pageSize: 10 }} columns={[
        { title: 'Version', dataIndex: 'version' }, { title: 'Title', dataIndex: 'title' }, { title: 'Access', dataIndex: 'classification' }, { title: 'Effective date', dataIndex: 'effectiveDate' },
        { title: 'Index', render: (_, document) => <>{document.model}<div>{document.dimension} dimensions · {document.chunks} chunks</div></> },
        { title: 'Checksum', render: (_, document) => <Typography.Text copyable={{ text: document.checksum }}>{document.checksum.slice(0, 12)}…</Typography.Text> },
      ]} />}
    </Modal>
  </>;
}
export default function DocumentAdmin() {
  const auth = useAuth();
  if (!auth.hasRole('ADMIN') || !auth.can('knowledge:manage')) return <Alert type="warning" message="Document management requires admin access." />;
  return <DocumentManager />;
}
