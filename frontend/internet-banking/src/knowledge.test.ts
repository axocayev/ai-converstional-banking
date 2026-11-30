import { beforeEach, expect, it, vi } from 'vitest';
vi.mock('./api', () => ({ request: vi.fn() }));
import { request } from './api';
import { documentFileError, uploadDocument, type BankDocument } from './knowledge';
const metadata = { title: 'Synthetic policy', classification: 'PUBLIC' as const, effectiveDate: '2026-01-01', requiredPermissions: [] };
beforeEach(() => vi.clearAllMocks());
it('rejects unsupported, empty, oversized and mismatched files before sending', async () => {
  for (const file of [new File(['x'], 'x.exe'), new File([], 'x.txt'), new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'x.pdf'), new File(['x'], 'x.pdf', { type: 'text/plain' })]) {
    expect(documentFileError(file)).not.toBeNull(); await expect(uploadDocument(metadata, file)).rejects.toThrow();
  }
  expect(request).not.toHaveBeenCalled();
});
it('supports browser text MIME and blank MIME while sending JSON metadata and a typed file part', async () => {
  vi.mocked(request).mockResolvedValue({ version: 1 });
  const file = new File(['# Synthetic terms'], 'policy.md'); expect(documentFileError(file)).toBeNull();
  await uploadDocument(metadata, file);
  const [path, body, method] = vi.mocked(request).mock.calls[0]; expect(path).toBe('knowledge/documents'); expect(method).toBe('POST');
  expect(body).toBeInstanceOf(FormData); const data = body as FormData;
  expect((data.get('metadata') as Blob).type).toBe('application/json'); expect(JSON.parse(await (data.get('metadata') as Blob).text())).toEqual(metadata);
  expect((data.get('file') as File).name).toBe('policy.md'); expect((data.get('file') as File).type).toBe('text/markdown');
  expect(documentFileError(new File(['text'], 'policy.md', { type: 'text/plain' }))).toBeNull();
});
it('replaces only the selected document and includes its expected version', async () => {
  vi.mocked(request).mockResolvedValue({ version: 5 });
  await uploadDocument(metadata, new File(['new'], 'policy.txt'), { documentId: 'synthetic-id', version: 4 } as BankDocument);
  expect(vi.mocked(request).mock.calls[0][0]).toBe('knowledge/documents/synthetic-id/versions?expectedVersion=4');
});
