import type { AuthResponse } from '../shared/types';

const SESSION_KEY = 'modern-banking.session';

/** Read the single tab-scoped session; discard malformed or expired stored credentials. */
export function readSession(): AuthResponse | null {
  const raw = sessionStorage.getItem(SESSION_KEY);
  if (!raw) return null;
  try {
    const value = JSON.parse(raw) as AuthResponse;
    if (typeof value.token !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(value.token)
      || !value.user || typeof value.user.id !== 'string' || typeof value.user.name !== 'string'
      || typeof value.user.email !== 'string' || !Number.isFinite(Date.parse(value.expiresAt))
      || Date.parse(value.expiresAt) <= Date.now()) {
      clearSession();
      return null;
    }
    return value;
  } catch {
    clearSession();
    return null;
  }
}

/** Persist only a server-issued credential in the current browser tab. */
export function saveSession(value: AuthResponse): void {
  sessionStorage.setItem(SESSION_KEY, JSON.stringify(value));
}

/** Remove local access and notify mounted protected views. */
export function clearSession(): void {
  sessionStorage.removeItem(SESSION_KEY);
  window.dispatchEvent(new Event('banking:session-ended'));
}
