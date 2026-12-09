import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, ApiError } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { Account, Dashboard } from '../shared/types';

/** Show owned persisted balances and create accounts without optimistic financial state. */
export default function AccountsPage() {
  const [dashboard, setDashboard] = useState<Dashboard | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [name, setName] = useState('');
  const [type, setType] = useState<Account['type']>('CHECKING');
  const [saving, setSaving] = useState(false);
  const [fields, setFields] = useState<Record<string, string>>({});
  const [createError, setCreateError] = useState('');
  const [created, setCreated] = useState<Account | null>(null);

  useEffect(() => { document.title = 'Your accounts | Modern Digital Banking'; }, []);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    api<Dashboard>('/dashboard', { signal: controller.signal })
      .then((data) => { if (!controller.signal.aborted) setDashboard(data); })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Unable to load your accounts.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [reload]);

  /** Validate the label before sending, then refresh authoritative totals after creation. */
  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const label = name.trim();
    if (!label || name.length > 30 || /[<>\x00-\x1f\x7f]/.test(name)) {
      setFields({ name: 'Use 1 to 30 characters without markup or control characters.' });
      return;
    }
    setFields({});
    setCreateError('');
    setCreated(null);
    setSaving(true);
    try {
      const account = await api<Account>('/accounts', { method: 'POST', body: JSON.stringify({ name: label, type }) });
      setCreated(account);
      setName('');
      setReload((value) => value + 1);
    } catch (failure) {
      setCreateError(failure instanceof Error ? failure.message : 'Unable to create your account.');
      if (failure instanceof ApiError) setFields(failure.details.errors);
    } finally { setSaving(false); }
  }

  return (
    <div className="accounts-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">YOUR MONEY, IN VIEW</p>
          <h1>Your accounts</h1>
          <p className="muted">A clear view of every account you own. All balances in USD.</p>
        </div>
        <a className="action-link" href="#create-account">Open an account</a>
      </div>
      {loading && <Feedback kind="loading">Loading your accounts…</Feedback>}
      {error && (
        <div>
          <Feedback kind="error">{error}</Feedback>
          <button className="secondary" onClick={() => setReload((value) => value + 1)}>Try again</button>
        </div>
      )}
      {!loading && !error && dashboard && (
        <>
          <section className="balance-summary" aria-label="Balance overview">
            <div>
              <p>Total balance</p>
              <p className="total-amount">{money(dashboard.totalBalance)}</p>
              <span>Across your owned accounts · USD</span>
            </div>
            <div className="account-count">
              <strong>{dashboard.accountCount}</strong>
              <span>{dashboard.accountCount === 1 ? 'account' : 'accounts'}</span>
            </div>
          </section>
          <div className="accounts-columns">
            <section aria-labelledby="account-list-title">
              <h2 id="account-list-title">Account overview</h2>
              {dashboard.accounts.length === 0 ? (
                <div className="empty-panel">
                  <h3>No accounts yet</h3>
                  <p className="muted">Open your first checking or savings account to get started.</p>
                </div>
              ) : (
                <ul className="account-list">
                  {dashboard.accounts.map((account) => (
                    <li key={account.id}>
                      <Link to={`/accounts/${account.id}`} className="account-row">
                        <div>
                          <strong>{account.name}</strong>
                          <span className="muted">{account.type === 'CHECKING' ? 'Checking' : 'Savings'} · •••• {account.id.slice(-4)}</span>
                        </div>
                        <div className="account-row-balance">
                          <strong>{money(account.balance)}</strong>
                          <span className="status-chip">{account.status}</span>
                        </div>
                      </Link>
                      {account.status === 'ACTIVE' && (
                        <nav className="account-movement-links" aria-label={account.name + ' actions'}>
                          <Link to={'/movement?accountId=' + account.id + '&action=deposit'}>Deposit</Link>
                          <Link to={'/movement?accountId=' + account.id + '&action=withdraw'}>Withdraw</Link>
                          <Link to={'/movement?accountId=' + account.id + '&action=transfer'}>Transfer</Link>
                        </nav>
                      )}
                    </li>
                  ))}
                </ul>
              )}
              <section className="activity-panel" aria-labelledby="activity-title">
                <h2 id="activity-title">Recent activity</h2>
                <Link to="/history">View all history</Link>
                {dashboard.recentActivity.length === 0 ? (
                  <p className="muted">No activity yet. Successful movements will appear here.</p>
                ) : (
                  <ul className="recent-activity-list">
                    {dashboard.recentActivity.map((item, index) => (
                      <li key={item.reference + item.accountId + index}>
                        <div>
                          <Link to={'/history?accountId=' + encodeURIComponent(item.accountId)}>
                            {dashboard.accounts.find(account => account.id === item.accountId)?.name || 'Account'} · •••• {item.accountId.slice(-4)}
                          </Link>
                          <strong>{item.description || item.type.replaceAll('_', ' ').toLowerCase()}</strong>
                          <span className="muted">
                            {item.type.replaceAll('_', ' ').toLowerCase()} · {new Date(item.createdAt).toLocaleDateString(undefined, { timeZone: 'UTC' })}
                          </span>
                        </div>
                        <strong className="ledger-money">
                          {item.type === 'DEPOSIT' || item.type === 'TRANSFER_IN' ? '+' : '−'}{money(item.amount)}
                        </strong>
                      </li>
                    ))}
                  </ul>
                )}
              </section>
            </section>
            <section className="create-account-panel" id="create-account" aria-labelledby="create-title">
              <p className="eyebrow">MAKE ROOM FOR YOUR PLANS</p>
              <h2 id="create-title">Open an account</h2>
              <p className="muted">Choose a name that means something to you. Every new account starts at $0.00.</p>
              <form onSubmit={create} noValidate>
                <label htmlFor="account-name">Account name</label>
                <input id="account-name" value={name} onChange={(event) => setName(event.target.value)}
                  maxLength={30} aria-required="true" aria-invalid={Boolean(fields.name)}
                  aria-describedby={fields.name ? 'account-name-error' : 'account-name-hint'} disabled={saving} />
                {fields.name ? <p className="field-error" id="account-name-error" role="alert">{fields.name}</p> :
                  <p className="field-hint" id="account-name-hint">1–30 characters. For example, Everyday checking.</p>}
                <label htmlFor="account-type">Account type</label>
                <select id="account-type" value={type} onChange={(event) => setType(event.target.value as Account['type'])}
                  aria-required="true" aria-invalid={Boolean(fields.type)} aria-describedby={fields.type ? 'account-type-error' : undefined} disabled={saving}>
                  <option value="CHECKING">Checking</option>
                  <option value="SAVINGS">Savings</option>
                </select>
                {fields.type && <p className="field-error" id="account-type-error" role="alert">{fields.type}</p>}
                {createError && <Feedback kind="error">{createError}</Feedback>}
                <button className="primary full-width" disabled={saving}>{saving ? 'Opening account…' : 'Create account'}</button>
              </form>
              {created && (
                <div className="creation-result">
                  <Feedback kind="success">{created.name} is ready.</Feedback>
                  <Link to={`/accounts/${created.id}`}>View your new account</Link>
                </div>
              )}
            </section>
          </div>
        </>
      )}
    </div>
  );
}

/** Format an exact USD decimal string without converting the financial amount to floating point. */
export function money(amount: string): string {
  const [whole, cents = '00'] = amount.split('.');
  return `$${whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',')}.${cents}`;
}
