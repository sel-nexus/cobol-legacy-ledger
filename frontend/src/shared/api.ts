import { clearSession, readSession } from '../auth/session';
import type { ErrorResponse } from './types';

/** Carry a safe network rejection with field messages and its HTTP status. */
export class ApiError extends Error {
  /** Preserve the public contract so forms can render server validation feedback. */
  constructor(public status: number, public details: ErrorResponse) {
    super(details.message);
    this.name = 'ApiError';
  }
}

/** Send a typed API request with the current opaque bearer credential.
 * Raises: ApiError for network or server failures; protected 401s clear local identity.
 */
export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const base = import.meta.env.VITE_API_BASE_URL || '/api/v1';
  const session = readSession();
  const headers = new Headers(options.headers);
  if (options.body) headers.set('Content-Type', 'application/json');
  if (session && path !== '/auth/login') headers.set('Authorization', `Bearer ${session.token}`);
  let response: Response;
  try {
    response = await fetch(`${base}${path}`, { ...options, headers, cache: 'no-store' });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error;
    throw new ApiError(0, { code: 'NETWORK_ERROR', message: 'Unable to connect. Please try again.', errors: {} });
  }
  if (!response.ok) {
    if (response.status === 401 && !['/auth/login', '/auth/register', '/auth/refresh'].includes(path)) clearSession();
    let details: ErrorResponse = { code: 'REQUEST_FAILED', message: 'Unable to complete the request.', errors: {} };
    try {
      const body = await response.json() as ErrorResponse;
      if (typeof body.message === 'string' && typeof body.code === 'string') details = { ...body, errors: body.errors || {} };
    } catch { /* Keep a safe fallback when a proxy returns a non-JSON error. */ }
    throw new ApiError(response.status, details);
  }
  if (response.status === 204) return undefined as T;
  return await response.json() as T;
}
