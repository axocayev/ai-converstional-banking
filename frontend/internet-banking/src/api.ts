import { auth, reportAuthProblem } from './auth';

export type Resource = 'customers' | 'accounts' | 'cards' | 'transfers' | 'loans' | 'deposits';
export type Entry = { id: string; createdAt: string; [key: string]: unknown };
export class ApiError extends Error {
  constructor(public status: number, message: string, public code?: string, public fieldErrors?: Record<string, string>, public correlationId?: string) { super(message); }
}
export async function request<T>(path: string, body?: unknown, method?: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE', idempotencyKey?: string): Promise<T> {
  try { await auth.updateToken(30); }
  catch {
    auth.clearToken();
    reportAuthProblem('expired');
    throw new ApiError(401, 'Your session has expired. Please sign in again.');
  }
  if (!auth.token) {
    reportAuthProblem('unauthorized');
    throw new ApiError(401, 'Please sign in to continue.');
  }
  const multipart = body instanceof FormData;
  const response = await fetch(`${import.meta.env.VITE_API_BASE_URL ?? '/api/v1'}/${path}`, {
    method: method ?? (body === undefined ? 'GET' : 'POST'),
    headers: { Authorization: `Bearer ${auth.token}`, ...(multipart ? {} : { 'Content-Type': 'application/json' }), 'X-Correlation-ID': crypto.randomUUID(), ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
    body: body === undefined ? undefined : multipart ? body : JSON.stringify(body),
  });
  if (!response.ok) {
    if (response.status === 401) { auth.clearToken(); reportAuthProblem('unauthorized'); }
    const error = await response.json().catch(() => ({}));
    if (response.status === 403 && error.code !== 'ADDITIONAL_AUTHENTICATION_REQUIRED') reportAuthProblem('forbidden');
    const fields = Object.entries(error.fieldErrors ?? {}).map(([key, value]) => `${key}: ${value}`).join(', ');
    throw new ApiError(response.status, `${error.message ?? `Request failed (${response.status})`}${fields ? ` — ${fields}` : ''} [${error.correlationId ?? 'no correlation ID'}]`, error.code, error.fieldErrors, error.correlationId);
  }
  return response.status === 204 ? undefined as T : response.json() as Promise<T>;
}
export function api<T>(resource: Resource, body?: unknown) { return request<T>(resource, body); }
