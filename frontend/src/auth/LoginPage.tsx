import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, ApiError } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { AuthResponse } from '../shared/types';
import { saveSession } from './session';

const demoPassword = 'Riverbank-demo-2026';
const customers = [
  { name: 'Maya Bennett', email: 'maya@example.com' },
  { name: 'Oliver Chen', email: 'oliver@example.com' },
];

/** Sign in with real customer credentials and present actionable rejection feedback. */
export default function LoginPage() {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [fields, setFields] = useState<Record<string, string>>({});

  /** Validate the form and exchange credentials once; preserve errors without exposing passwords. */
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (loading) return;
    const invalid: Record<string, string> = {};
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) invalid.email = 'Enter a valid email address.';
    if (password.length < 12 || new TextEncoder().encode(password).length > 72) {
      invalid.password = 'Use 12 to 72 UTF-8 bytes for your password.';
    }
    setFields(invalid);
    setError('');
    if (Object.keys(invalid).length) return;
    setLoading(true);
    try {
      const response = await api<AuthResponse>('/auth/login', {
        method: 'POST', body: JSON.stringify({ email: email.trim(), password }),
      });
      saveSession(response);
      navigate('/', { replace: true });
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Unable to sign in. Please try again.');
      if (failure instanceof ApiError) setFields(failure.details.errors);
    } finally { setLoading(false); }
  }

  return (
    <main className="login-shell" id="main-content">
      <section className="login-story" aria-label="Modern Digital Banking">
        <a className="brand brand-light" href="/login">
          <span className="brand-mark" aria-hidden="true">M</span>
          <span>Modern Digital Banking</span>
        </a>
        <div>
          <p className="eyebrow">YOUR PERSONAL BANKING PORTAL</p>
          <h1>
            A clearer place
            <br />
            to begin.
          </h1>
          <p className="story-copy">Your identity. Your access. A secure session that stays in your control.</p>
        </div>
        <p className="story-footnote">Customer access · Demonstration environment</p>
      </section>
      <section className="login-panel" aria-labelledby="login-heading">
        <p className="eyebrow">WELCOME BACK</p>
        <h2 id="login-heading">Sign in to your portal</h2>
        <p className="muted">Enter your credentials to start a secure session.</p>
        <form noValidate onSubmit={submit} aria-busy={loading}>
          <label htmlFor="demo-customer">Try a demo customer</label>
          <select id="demo-customer" defaultValue="" disabled={loading} onChange={(event) => {
            setEmail(event.target.value);
            setPassword(event.target.value ? demoPassword : '');
            setError('');
            setFields({});
          }}>
            <option value="">Choose a customer</option>
            {customers.map((customer) => (
              <option key={customer.email} value={customer.email}>
                {customer.name} · Customer · {customer.email}
              </option>
            ))}
          </select>
          <p className="field-hint">Public demo identities only. Never use a real banking password.</p>
          <div className="form-divider" />
          <label htmlFor="email">Email address</label>
          <input id="email" type="email" autoComplete="username" required aria-required="true"
            value={email} disabled={loading} aria-invalid={Boolean(fields.email)}
            aria-describedby={fields.email ? 'email-error' : undefined}
            onChange={(event) => setEmail(event.target.value)} />
          {fields.email && <p id="email-error" className="field-error" role="alert">{fields.email}</p>}
          <label htmlFor="password">Password</label>
          <input id="password" type="password" autoComplete="current-password" required aria-required="true"
            value={password} disabled={loading} aria-invalid={Boolean(fields.password)}
            aria-describedby={fields.password ? 'password-error' : undefined}
            onChange={(event) => setPassword(event.target.value)} />
          {fields.password && <p id="password-error" className="field-error" role="alert">{fields.password}</p>}
          {error && <Feedback kind="error">{error}</Feedback>}
          <button className="primary full-width" type="submit" disabled={loading}>
            {loading ? 'Signing in…' : 'Sign in'}
          </button>
          {loading && <Feedback kind="loading">Checking your credentials…</Feedback>}
        </form>
        <p className="session-note">Sessions expire automatically. Signing out revokes access immediately.</p>
        <p className="session-note">New customer? <Link to="/register">Create your profile</Link></p>
      </section>
    </main>
  );
}
