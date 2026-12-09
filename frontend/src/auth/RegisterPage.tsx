import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, ApiError } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { User } from '../shared/types';

/** Create a customer identity with field feedback and an explicit sign-in next step. */
export default function RegisterPage() {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fields, setFields] = useState<Record<string, string>>({});
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [registered, setRegistered] = useState<User | null>(null);

  /** Validate locally, then persist once without saving a session or logging credentials. */
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (loading) return;
    const invalid: Record<string, string> = {};
    const cleanName = name.trim();
    const cleanEmail = email.trim().toLowerCase();
    if (!cleanName || cleanName.length > 30 || !/^[\p{L}\p{M} .'-]+$/u.test(cleanName)) {
      invalid.name = 'Use 1 to 30 characters: letters, spaces, apostrophes, periods or hyphens.';
    }
    if (cleanEmail.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleanEmail)) {
      invalid.email = 'Enter a valid email address of at most 254 characters.';
    }
    if (!password.trim() || password.length < 12 || new TextEncoder().encode(password).length > 72) {
      invalid.password = 'Use at least 12 characters and at most 72 UTF-8 bytes for your password.';
    }
    setFields(invalid);
    setError('');
    if (Object.keys(invalid).length) return;
    setLoading(true);
    try {
      const user = await api<User>('/auth/register', {
        method: 'POST', body: JSON.stringify({ name: cleanName, email: cleanEmail, password }),
      });
      setRegistered(user);
      setPassword('');
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Unable to register. Please try again.');
      if (failure instanceof ApiError) setFields(failure.details.errors);
    } finally { setLoading(false); }
  }

  return (
    <main className="login-shell" id="main-content">
      <section className="login-story" aria-label="Modern Digital Banking">
        <Link className="brand brand-light" to="/login">
          <span className="brand-mark" aria-hidden="true">M</span>
          <span>Modern Digital Banking</span>
        </Link>
        <div>
          <p className="eyebrow">YOUR PERSONAL BANKING PORTAL</p>
          <h1>Your next chapter starts here.</h1>
          <p className="story-copy">Create your customer identity. Then sign in to access your personal portal.</p>
        </div>
        <p className="story-footnote">Customer access · Demonstration environment</p>
      </section>
      <section className="login-panel" aria-labelledby="register-heading">
        <p className="eyebrow">NEW CUSTOMER</p>
        <h2 id="register-heading">Create your profile</h2>
        {registered ? (
          <>
            <Feedback kind="success">Your profile is ready, {registered.name}.</Feedback>
            <p className="muted">Registered as {registered.email}. Sign in with your new credentials to continue.</p>
            <Link className="primary" to="/login">Continue to sign in</Link>
          </>
        ) : (
          <>
            <p className="muted">Never use a real banking password in this demonstration.</p>
            <form noValidate onSubmit={submit} aria-busy={loading}>
              <label htmlFor="name">Full name</label>
              <input id="name" autoComplete="name" required aria-required="true" value={name}
                disabled={loading} aria-invalid={Boolean(fields.name)}
                aria-describedby={fields.name ? 'name-error' : undefined}
                onChange={(event) => setName(event.target.value)} />
              {fields.name && <p id="name-error" className="field-error" role="alert">{fields.name}</p>}
              <label htmlFor="email">Email address</label>
              <input id="email" type="email" autoComplete="username" required aria-required="true" value={email}
                disabled={loading} aria-invalid={Boolean(fields.email)}
                aria-describedby={fields.email ? 'email-error' : undefined}
                onChange={(event) => setEmail(event.target.value)} />
              {fields.email && <p id="email-error" className="field-error" role="alert">{fields.email}</p>}
              <label htmlFor="password">Password</label>
              <input id="password" type="password" autoComplete="new-password" required aria-required="true"
                value={password} disabled={loading} aria-invalid={Boolean(fields.password)}
                aria-describedby={fields.password ? 'password-hint password-error' : 'password-hint'}
                onChange={(event) => setPassword(event.target.value)} />
              <p id="password-hint" className="field-hint">At least 12 characters; at most 72 UTF-8 bytes.</p>
              {fields.password && <p id="password-error" className="field-error" role="alert">{fields.password}</p>}
              {error && <Feedback kind="error">{error}</Feedback>}
              <button className="primary full-width" type="submit" disabled={loading}>
                {loading ? 'Creating profile…' : 'Create profile'}
              </button>
              {loading && <Feedback kind="loading">Creating your customer identity…</Feedback>}
            </form>
          </>
        )}
        <p className="session-note">Already registered? <Link to="/login">Sign in</Link></p>
      </section>
    </main>
  );
}
