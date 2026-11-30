import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('./auth', () => ({ auth: { updateToken: vi.fn(), clearToken: vi.fn(), token: 'demo-token' }, reportAuthProblem: vi.fn() }));
import { api, request } from './api';
import { auth, reportAuthProblem } from './auth';

beforeEach(() => { vi.clearAllMocks(); vi.mocked(auth.updateToken).mockResolvedValue(false); });
afterEach(() => vi.unstubAllGlobals());
describe('authenticated API client', () => {
  it('refreshes the token and sends bearer authorization and a correlation ID', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('[]', { status: 200 }));
    vi.stubGlobal('fetch', fetchMock);
    expect(await api('accounts')).toEqual([]);
    expect(auth.updateToken).toHaveBeenCalledWith(30);
    const [url, options] = fetchMock.mock.calls[0];
    expect(url).toBe('/api/v1/accounts');
    expect(options.headers.Authorization).toBe('Bearer demo-token');
    expect(options.headers['X-Correlation-ID']).toMatch(/^[0-9a-f-]{36}$/);
  });
  it('retains validation details and server correlation IDs', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      message: 'Request validation failed', correlationId: 'request-123', fieldErrors: { currency: 'must match' },
    }), { status: 400 })));
    await expect(api('accounts', { currency: 'invalid' })).rejects.toThrow('currency: must match [request-123]');
  });
  it.each([401, 403])('distinguishes HTTP %s', async status => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status })));
    await expect(api('accounts')).rejects.toMatchObject({ status });
    expect(reportAuthProblem).toHaveBeenCalledWith(status === 401 ? 'unauthorized' : 'forbidden');
    if (status === 401) expect(auth.clearToken).toHaveBeenCalled();
    else expect(auth.clearToken).not.toHaveBeenCalled();
  });
  it('expires the session on refresh failure without sending an API request', async () => {
    const fetchMock = vi.fn(); vi.stubGlobal('fetch', fetchMock);
    vi.mocked(auth.updateToken).mockRejectedValue(new Error('Refresh denied'));
    await expect(api('accounts')).rejects.toMatchObject({ status: 401 });
    expect(reportAuthProblem).toHaveBeenCalledWith('expired');
    expect(auth.clearToken).toHaveBeenCalled();
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

it('retains the application idempotency key across a network retry without persisting tokens', async () => {
  const fetchMock = vi.fn().mockRejectedValueOnce(new TypeError('Connection lost')).mockResolvedValueOnce(new Response('{"id":"application-1"}', { status: 201 }));
  vi.stubGlobal('fetch', fetchMock);
  const body = { productId: 'product', disbursementAccountId: 'account', amount: '1000.00', termMonths: 12 };
  await expect(request('loans/applications', body, 'POST', 'same-attempt-key')).rejects.toThrow('Connection lost');
  await expect(request('loans/applications', body, 'POST', 'same-attempt-key')).resolves.toEqual({ id: 'application-1' });
  for (const [, options] of fetchMock.mock.calls) {
    expect(options.headers['Idempotency-Key']).toBe('same-attempt-key');
    expect(options.headers.Authorization).toBe('Bearer demo-token');
  }
});

it('keeps a step-up challenge in the transfer workflow without granting access or redirecting to forbidden', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({code:'ADDITIONAL_AUTHENTICATION_REQUIRED',message:'Complete bank authentication'}),{status:403})));
  await expect(request('ai/transfers/action/confirm',{confirmed:true},'POST')).rejects.toMatchObject({status:403,code:'ADDITIONAL_AUTHENTICATION_REQUIRED'});
  expect(reportAuthProblem).not.toHaveBeenCalled();
  expect(auth.clearToken).not.toHaveBeenCalled();
});

it('sends multipart bodies without overriding the browser boundary and still refreshes authentication', async () => {
  const fetchMock = vi.fn().mockResolvedValue(new Response('{"version":1}', { status: 201 }));
  vi.stubGlobal('fetch', fetchMock);
  const data = new FormData(); data.append('file', new Blob(['synthetic'], { type: 'text/plain' }), 'policy.txt');
  await expect(request('knowledge/documents', data, 'POST')).resolves.toEqual({ version: 1 });
  const [, options] = fetchMock.mock.calls[0];
  expect(options.body).toBe(data); expect(options.headers).not.toHaveProperty('Content-Type');
  expect(options.headers.Authorization).toBe('Bearer demo-token'); expect(auth.updateToken).toHaveBeenCalledWith(30);
});

it('handles document deletion with an empty 204 response without trying to parse JSON', async () => {
  const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 })); vi.stubGlobal('fetch', fetchMock);
  await expect(request('knowledge/documents/synthetic-id', undefined, 'DELETE')).resolves.toBeUndefined();
  expect(fetchMock.mock.calls[0][1].method).toBe('DELETE'); expect(fetchMock.mock.calls[0][1].body).toBeUndefined();
});
