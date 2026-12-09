import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { Account } from '../shared/types';
import { money } from './AccountsPage';

/** Read an owned account from the API; missing and foreign accounts share the same error state. */
export default function AccountDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [account, setAccount] = useState<Account | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  useEffect(() => {
    document.title = `${account?.name || 'Account details'} | Modern Digital Banking`;
  }, [account]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    setAccount(null);
    api<Account>(`/accounts/${encodeURIComponent(id || '')}`, { signal: controller.signal })
      .then((data) => { if (!controller.signal.aborted) setAccount(data); })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Unable to load this account.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [id, reload]);
  return (
    <div className="accounts-page">
      <Link to="/">← All accounts</Link>
      {loading && <Feedback kind="loading">Loading account details…</Feedback>}
      {error && (
        <div>
          <h1>Account unavailable</h1>
          <Feedback kind="error">{error}</Feedback>
          <button className="secondary" onClick={() => setReload((value) => value + 1)}>Try again</button>
        </div>
      )}
      {!loading && !error && account && (
        <>
          <p className="eyebrow">ACCOUNT DETAILS</p>
          <h1>{account.name}</h1>
          <section className="balance-summary" aria-label="Account balance">
            <div>
              <p>Current balance</p>
              <p className="total-amount">{money(account.balance)}</p>
              <span>{account.currency}</span>
            </div>
            <span className="status-chip">{account.status}</span>
          </section>
          {account.status === 'ACTIVE' && (
            <nav className="movement-actions" aria-label="Account actions">
              <Link className="action-link" to={'/movement?accountId=' + account.id + '&action=deposit'}>Deposit</Link>
              <Link className="action-link" to={'/movement?accountId=' + account.id + '&action=withdraw'}>Withdraw</Link>
              <Link className="action-link" to={'/movement?accountId=' + account.id + '&action=transfer'}>Transfer</Link>
            </nav>
          )}
          <Link className="action-link" to={'/history?accountId=' + encodeURIComponent(account.id)}>View account history</Link>
          <dl className="session-details detail-panel">
            <div>
              <dt>Account number</dt>
              <dd>•••• {account.id.slice(-4)}</dd>
            </div>
            <div>
              <dt>Account type</dt>
              <dd>{account.type === 'CHECKING' ? 'Checking' : 'Savings'}</dd>
            </div>
            <div>
              <dt>Opened</dt>
              <dd>{new Date(account.createdAt).toLocaleDateString(undefined, { year: 'numeric', month: 'long', day: 'numeric' })}</dd>
            </div>
          </dl>
        </>
      )}
    </div>
  );
}
