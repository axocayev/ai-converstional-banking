import { request } from './api';

export type Classification = 'PUBLIC' | 'CUSTOMER' | 'STAFF' | 'RESTRICTED';
export type DocumentMetadata = { title: string; classification: Classification; effectiveDate: string; requiredPermissions: string[] };
export type BankDocument = DocumentMetadata & { documentId: string; version: number; checksum: string; model: string; dimension: number; chunks: number; createdAt: string };
const formats: Record<string, string> = { pdf: 'application/pdf', docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', txt: 'text/plain', md: 'text/markdown', markdown: 'text/markdown' };
export function documentFileError(file: File): string | null {
  const extension = file.name.split('.').pop()?.toLowerCase() ?? '';
  const mime = formats[extension];
  if (!mime) return 'Choose a PDF, DOCX, TXT or Markdown file.';
  if (file.size === 0 || file.size > 5 * 1024 * 1024) return 'The file must contain 1 byte to 5 MiB.';
  if (file.type && file.type !== mime && !(mime === 'text/markdown' && file.type === 'text/plain')) return 'The file type does not match its extension.';
  return null;
}
export function uploadDocument(metadata: DocumentMetadata, file: File, replacement?: BankDocument): Promise<BankDocument> {
  const error = documentFileError(file);
  if (error) return Promise.reject(new Error(error));
  const data = new FormData();
  data.append('metadata', new Blob([JSON.stringify(metadata)], { type: 'application/json' }));
  // Some browsers leave text/Markdown MIME empty; the server independently validates the actual bytes.
  data.append('file', new Blob([file], { type: formats[file.name.split('.').pop()!.toLowerCase()] }), file.name);
  return request<BankDocument>(replacement ? `knowledge/documents/${replacement.documentId}/versions?expectedVersion=${replacement.version}` : 'knowledge/documents', data, 'POST');
}
