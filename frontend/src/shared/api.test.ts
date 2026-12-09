import { describe, expect, it, vi } from 'vitest';
import { api, ApiError } from './api';

describe('Shared API client', () => {
  it('returns the successful JSON response through the real client', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({ name: 'Maya' })));
    await expect(api('/auth/me')).resolves.toEqual({ name: 'Maya' });
  });

  it('rethrows the original AbortError rather than converting cancellation into a network error', async () => {
    const controller = new AbortController();
    controller.abort();
    const aborted = new DOMException('The request was aborted.', 'AbortError');
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValue(aborted);

    await expect(api('/auth/me', { signal: controller.signal })).rejects.toBe(aborted);
    expect(fetch.mock.calls[0][1]?.signal).toBe(controller.signal);
  });

  it('wraps an ordinary network failure with safe retry feedback', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('internal connection details'));
    await expect(api('/auth/me')).rejects.toMatchObject({
      name: 'ApiError', status: 0,
      details: { code: 'NETWORK_ERROR', message: 'Unable to connect. Please try again.', errors: {} },
    });
  });

  it('keeps the HTTP status and safe fallback when a proxy returns non-JSON HTML', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(
      '<html>private upstream host failed</html>',
      { status: 502, headers: { 'Content-Type': 'text/html' } },
    ));
    const failure = await api('/auth/me').catch((error: unknown) => error);
    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      name: 'ApiError', status: 502, message: 'Unable to complete the request.',
      details: { code: 'REQUEST_FAILED', message: 'Unable to complete the request.', errors: {} },
    });
    expect((failure as ApiError).message).not.toContain('private upstream');
  });
});
