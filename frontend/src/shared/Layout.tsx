import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api } from './api';
import { Feedback } from './Feedback';
import type { User } from './types';
import { clearSession, readSession } from '../auth/session';

/** Verify the current session before showing the first-slice customer state. */
export default function Layout() {
  const navigate = useNavigate();
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [signingOut, setSigningOut] = useState(false);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    api<User>('/auth/me', { signal: controller.signal })
      .then(setUser)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Unable to verify your session.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [reload]);

  useEffect(() => {
    /** Redirect any mounted protected page when the shared client ends the session. */
    const ended = () => navigate('/login', { replace: true });
    window.addEventListener('banking:session-ended', ended);
    const expires = readSession()?.expiresAt;
    const timer = window.setTimeout(clearSession, expires ? Math.max(0, Date.parse(expires) - Date.now()) : 0);
    return () => { window.removeEventListener('banking:session-ended', ended); window.clearTimeout(timer); };
  }, [navigate]);

  /** Revoke server access before clearing local state; offer retry if the server is unavailable. */
  async function signOut() {
    setSigningOut(true);
    setError('');
    try {
      await api<void>('/auth/logout', { method: 'POST' });
      clearSession();
      navigate('/login', { replace: true });
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Unable to sign out. Please try again.');
    } finally { setSigningOut(false); }
  }

  return (
    <>
      <a className="skip-link" href="#main-content">Skip to content</a>
      <header className="portal-header">
        <Link to="/" className="brand">
          <span className="brand-mark" aria-hidden="true">M</span>
          <span>Modern Digital Banking</span>
        </Link>
        <nav aria-label="Customer navigation">
          <Link to="/" aria-current="page">Your session</Link>
          <button className="secondary" onClick={signOut} disabled={signingOut}>
            {signingOut ? 'Signing out…' : 'Sign out'}
          </button>
        </nav>
      </header>
      <main className="portal-main" id="main-content">
        <p className="eyebrow">CUSTOMER PORTAL</p>
        <h1>Your session</h1>
        {loading && <Feedback kind="loading">Verifying your session…</Feedback>}
        {error && <Feedback kind="error">{error}</Feedback>}
        {!loading && !user && (
          <button className="primary" onClick={() => setReload((value) => value + 1)}>Try again</button>
        )}
        {!loading && user && (
          <section className="session-card" aria-label="Authenticated customer">
            <div className="identity-row">
              <span className="avatar" aria-hidden="true">
                {user.name.split(' ').map((part) => part[0]).slice(0, 2).join('')}
              </span>
              <div>
                <span className="status-chip">Signed in</span>
                <h2>Welcome, {user.name}</h2>
                <p className="muted">Your identity has been verified by the banking service.</p>
              </div>
            </div>
            <dl className="session-details">
              <div>
                <dt>Customer</dt>
                <dd>{user.name}</dd>
              </div>
              <div>
                <dt>Email address</dt>
                <dd>{user.email}</dd>
              </div>
              <div>
                <dt>Session expires</dt>
                <dd>{new Date(readSession()?.expiresAt || '').toLocaleString()}</dd>
              </div>
            </dl>
            <p className="session-note">This first release provides customer sign-in and session control. Sign out when you finish.</p>
          </section>
        )}
      </main>
    </>
  );
}
