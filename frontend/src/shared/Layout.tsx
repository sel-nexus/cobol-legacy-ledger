import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom';
import { api } from './api';
import { Feedback } from './Feedback';
import type { User } from './types';
import { clearSession, readSession } from '../auth/session';

/** Verify identity and provide navigation and logout for every protected customer page. */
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
          <NavLink to="/" end>Accounts</NavLink>
          <NavLink to="/movement">Move money</NavLink>
          <NavLink to="/history">History</NavLink>
          <button className="secondary" onClick={signOut} disabled={signingOut}>
            {signingOut ? 'Signing out…' : 'Sign out'}
          </button>
        </nav>
      </header>
      <main className="portal-main" id="main-content">
        {loading && <Feedback kind="loading">Verifying your session…</Feedback>}
        {error && <Feedback kind="error">{error}</Feedback>}
        {!loading && !user && (
          <button className="primary" onClick={() => setReload((value) => value + 1)}>Try again</button>
        )}
        {!loading && user && (
          <>
            <section className="customer-welcome" aria-label="Authenticated customer">
              <div className="identity-row">
                <span className="avatar" aria-hidden="true">
                  {user.name.split(' ').map((part) => part[0]).slice(0, 2).join('')}
                </span>
                <div>
                  <h2>Welcome, {user.name}</h2>
                  <p className="muted">{user.email}</p>
                </div>
              </div>
            </section>
            <Outlet />
          </>
        )}
      </main>
    </>
  );
}
