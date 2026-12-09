import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { Account, HistoryResponse } from '../shared/types';
import { money } from '../accounts/AccountsPage';

const filterKeys = ['accountId', 'q', 'type', 'from', 'to', 'size'] as const;
/** Read filters from the URL so refresh, sharing and browser history preserve the view. */
function readFilters(params: URLSearchParams): Record<typeof filterKeys[number], string> {
  return { accountId: params.get('accountId') || '', q: params.get('q') || '', type: params.get('type') || '',
    from: params.get('from') || '', to: params.get('to') || '', size: params.get('size') || '20' };
}
/** Search real owned movements with URL-driven filters and authoritative pagination. */
export default function HistoryPage() {
  const [params, setParams] = useSearchParams();
  const query = params.toString();
  const [filters, setFilters] = useState(() => readFilters(params));
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [data, setData] = useState<HistoryResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [fieldError, setFieldError] = useState('');
  const [reload, setReload] = useState(0);
  useEffect(() => { document.title = 'History | Modern Digital Banking'; }, []);
  useEffect(() => { setFilters(readFilters(new URLSearchParams(query))); setFieldError(''); }, [query]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError(''); setData(null);
    Promise.all([api<HistoryResponse>('/history' + (query ? '?' + query : ''), { signal: controller.signal }),
      api<{ items: Account[] }>('/accounts', { signal: controller.signal })])
      .then(([history, owned]) => { if (!controller.signal.aborted) { setData(history); setAccounts(owned.items); } })
      .catch((failure: unknown) => { if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Unable to load history.'); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [query, reload]);
  /** Apply validated dates and reset paging whenever a filter changes. */
  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (filters.from && filters.to && filters.from > filters.to) { setFieldError('End date must be on or after start date.'); return; }
    setFieldError('');
    const next = new URLSearchParams();
    for (const key of filterKeys) if (filters[key]) next.set(key, filters[key]);
    next.set('page', '0'); setParams(next);
  }
  /** Move through server pages without discarding applied filters. */
  function changePage(page: number) { const next = new URLSearchParams(params); next.set('page', String(page)); setParams(next); }
  return (
    <div className="history-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">EVERY MOVEMENT, IN VIEW</p>
          <h1>History</h1>
          <p className="muted">Search your account activity. Dates include the whole day in UTC. All amounts in USD.</p>
        </div>
        <Link className="action-link" to="/movement">Move money</Link>
      </div>
      <form className="history-filters" onSubmit={apply}>
        <div>
          <label htmlFor="history-account">Account</label>
          <select id="history-account" value={filters.accountId} onChange={e => setFilters({ ...filters, accountId: e.target.value })}>
            <option value="">All accounts</option>
            {accounts.map(account => <option key={account.id} value={account.id}>{account.name} · •••• {account.id.slice(-4)}</option>)}
          </select>
        </div>
        <div>
          <label htmlFor="history-search">Description or reference</label>
          <input
            id="history-search"
            type="search"
            maxLength={100}
            value={filters.q}
            onChange={e => setFilters({ ...filters, q: e.target.value })}
            aria-describedby="history-search-hint"
          />
          <span id="history-search-hint" className="field-hint">Up to 100 characters; % and _ are literal text.</span>
        </div>
        <div>
          <label htmlFor="history-type">Movement type</label>
          <select id="history-type" value={filters.type} onChange={e => setFilters({ ...filters, type: e.target.value })}>
            <option value="">All types</option>
            <option value="DEPOSIT">Deposit</option>
            <option value="WITHDRAWAL">Withdrawal</option>
            <option value="TRANSFER_IN">Transfer in</option>
            <option value="TRANSFER_OUT">Transfer out</option>
          </select>
        </div>
        <div>
          <label htmlFor="history-from">From date (UTC)</label>
          <input id="history-from" type="date" value={filters.from} onChange={e => setFilters({ ...filters, from: e.target.value })} />
        </div>
        <div>
          <label htmlFor="history-to">To date (UTC)</label>
          <input
            id="history-to"
            type="date"
            value={filters.to}
            onChange={e => setFilters({ ...filters, to: e.target.value })}
            aria-invalid={Boolean(fieldError)}
            aria-describedby={fieldError ? 'history-date-error' : undefined}
          />
          {fieldError && <p className="field-error" id="history-date-error" role="alert">{fieldError}</p>}
        </div>
        <div>
          <label htmlFor="history-size">Rows per page</label>
          <select id="history-size" value={filters.size} onChange={e => setFilters({ ...filters, size: e.target.value })}>
            {[5, 10, 20, 50, 100].map(size => <option key={size} value={size}>{size}</option>)}
          </select>
        </div>
        <div className="history-filter-actions">
          <button className="primary" disabled={loading}>Apply filters</button>
          <button
            type="button"
            className="secondary"
            onClick={() => { setFilters(readFilters(new URLSearchParams())); setFieldError(''); setParams({}); }}
          >
            Clear filters
          </button>
        </div>
      </form>
      {loading && <Feedback kind="loading">Loading history…</Feedback>}
      {error && (
        <div>
          <Feedback kind="error">{error}</Feedback>
          <button className="secondary" onClick={() => setReload(value => value + 1)}>Try again</button>
        </div>
      )}
      {!loading && !error && data && (
        <section aria-label="History results">
          <p role="status">{data.total} {data.total === 1 ? 'movement' : 'movements'} found</p>
          {data.items.length === 0 ? (
            <div className="empty-panel">
              <h2>No movements found</h2>
              <p className="muted">Try a wider date range or clear the filters. Successful movements appear here after they are saved.</p>
            </div>
          ) : (
            <div className="history-table-scroll" role="region" aria-label="Movement ledger" tabIndex={0}>
              <table className="history-table">
                <caption>Newest movements first</caption>
                <thead>
                  <tr>
                    <th scope="col">Date (UTC)</th>
                    <th scope="col">Account / movement</th>
                    <th scope="col">Amount</th>
                    <th scope="col">Balance after</th>
                  </tr>
                </thead>
                <tbody>
                  {data.items.map(item => (
                    <tr key={item.id}>
                      <td>
                        <time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleString(undefined, { timeZone: 'UTC' })}</time>
                      </td>
                      <td>
                        <Link to={'/accounts/' + encodeURIComponent(item.accountId)}>
                          {accounts.find(account => account.id === item.accountId)?.name || 'Account'} · •••• {item.accountId.slice(-4)}
                        </Link>
                        <span className="ledger-type">{item.type.replaceAll('_', ' ').toLowerCase()}</span>
                        <span>{item.description || 'No description'}</span>
                        <small className="muted ledger-reference">Reference: {item.reference}</small>
                      </td>
                      <td className="ledger-money">{item.type === 'DEPOSIT' || item.type === 'TRANSFER_IN' ? '+' : '−'}{money(item.amount)}</td>
                      <td className="ledger-money">{money(item.balanceAfter)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <nav className="history-pagination" aria-label="History pagination">
            <button className="secondary" disabled={data.page === 0} onClick={() => changePage(data.page - 1)}>Previous page</button>
            <span>Page {data.page + 1} of {Math.max(1, Math.ceil(data.total / data.size))}</span>
            <button className="secondary" disabled={(data.page + 1) * data.size >= data.total} onClick={() => changePage(data.page + 1)}>Next page</button>
          </nav>
        </section>
      )}
    </div>
  );
}
