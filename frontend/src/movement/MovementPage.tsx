import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, ApiError } from '../shared/api';
import { Feedback } from '../shared/Feedback';
import type { Account, MovementResponse, TransferResponse } from '../shared/types';
import { money } from '../accounts/AccountsPage';

type Action = 'deposit' | 'withdraw' | 'transfer';
const labels: Record<Action, string> = { deposit: 'Deposit', withdraw: 'Withdraw', transfer: 'Transfer' };

/** Review and confirm real money movements without optimistic financial state. */
export default function MovementPage() {
  const [params, setParams] = useSearchParams();
  const action: Action = params.get('action') === 'withdraw' ? 'withdraw' : params.get('action') === 'transfer' ? 'transfer' : 'deposit';
  const sourceId = params.get('accountId') || '';
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [reload, setReload] = useState(0);
  const [targetId, setTargetId] = useState('');
  const [amount, setAmount] = useState('');
  const [description, setDescription] = useState('');
  const [fields, setFields] = useState<Record<string, string>>({});
  const [review, setReview] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [result, setResult] = useState<MovementResponse | TransferResponse | null>(null);
  const reviewHeading = useRef<HTMLHeadingElement>(null);
  const source = accounts.find(account => account.id === sourceId);
  const target = accounts.find(account => account.id === targetId);
  useEffect(() => { document.title = 'Move money | Modern Digital Banking'; }, []);
  useEffect(() => { if (review) reviewHeading.current?.focus(); }, [review]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError('');
    api<{ items: Account[] }>('/accounts', { signal: controller.signal })
      .then(data => { if (!controller.signal.aborted) setAccounts(data.items); })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setLoadError(failure instanceof Error ? failure.message : 'Unable to load accounts.');
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [reload]);
  /** Clear prior review and feedback when changing the intended operation. */
  function change(nextAction: Action, nextAccount: string) {
    setParams({ action: nextAction, ...(nextAccount ? { accountId: nextAccount } : {}) });
    setReview(false);
    setResult(null);
    setError('');
    setFields({});
  }
  /** Validate syntax using integer cents before presenting a review. */
  function prepare(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const errors: Record<string, string> = {};
    if (!source || source.status !== 'ACTIVE') errors.sourceAccountId = 'Choose an active account you own.';
    if (action === 'transfer' && (!target || target.status !== 'ACTIVE' || targetId === sourceId))
      errors.targetAccountId = 'Choose a different active account you own.';
    if (!/^[0-9]{1,10}(\.[0-9]{1,2})?$/.test(amount)) errors.amount = 'Use a positive amount with at most two decimal places.';
    else {
      const [whole, fraction = ''] = amount.split('.');
      const cents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, '0'));
      if (cents <= 0n || cents > 999999999999n) errors.amount = 'Use an amount from $0.01 to $9,999,999,999.99.';
    }
    if (description.length > 40 || /[<>\x00-\x1f\x7f]/.test(description))
      errors.description = 'Use at most 40 characters without markup or control characters.';
    setFields(errors);
    setError('');
    setResult(null);
    if (Object.keys(errors).length === 0) setReview(true);
  }
  /** Submit once after confirmation and display only server-returned committed balances. */
  async function confirm() {
    if (saving) return;
    setSaving(true);
    setError('');
    try {
      const body = { amount, description };
      const response = action === 'transfer'
        ? await api<TransferResponse>('/transfers', {
          method: 'POST', body: JSON.stringify({ ...body, sourceAccountId: sourceId, targetAccountId: targetId }),
        })
        : await api<MovementResponse>('/accounts/' + encodeURIComponent(sourceId) + '/' + action,
          { method: 'POST', body: JSON.stringify(body) });
      setResult(response);
      setReview(false);
      setAmount('');
      setDescription('');
      setReload(value => value + 1);
    } catch (failure) {
      const message = failure instanceof Error ? failure.message : 'Unable to move money.';
      setError(failure instanceof ApiError && failure.status === 0
        ? message + ' The outcome is unknown. Check your account balances before retrying.'
        : message + ' No movement was completed.');
      if (failure instanceof ApiError) setFields(failure.details.errors);
      setReview(false);
    } finally { setSaving(false); }
  }
  return (
    <div className="movement-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">MAKE YOUR NEXT MOVE</p>
          <h1>Move money</h1>
          <p className="muted">Deposit, withdraw or transfer between your own USD accounts.</p>
        </div>
        <Link to="/">All accounts</Link>
      </div>
      {result && (
        <section className="detail-panel" aria-label="Movement confirmation">
          <Feedback kind="success">{labels[action]} completed.</Feedback>
          {'reference' in result ? (
            <dl className="session-details">
              <div>
                <dt>Transfer reference</dt>
                <dd>{result.reference}</dd>
              </div>
              <div>
                <dt>Source balance</dt>
                <dd>{money(result.sourceBalance)}</dd>
              </div>
              <div>
                <dt>Target balance</dt>
                <dd>{money(result.targetBalance)}</dd>
              </div>
            </dl>
          ) : (
            <dl className="session-details">
              <div>
                <dt>Amount</dt>
                <dd>{money(result.amount)}</dd>
              </div>
              <div>
                <dt>Balance after</dt>
                <dd>{money(result.balanceAfter)}</dd>
              </div>
              <div>
                <dt>Confirmation</dt>
                <dd>{result.id}</dd>
              </div>
            </dl>
          )}
          <Link to={'/accounts/' + sourceId}>View account balance</Link>
          <button className="secondary" onClick={() => setResult(null)}>Clear confirmation</button>
        </section>
      )}
      {loading && <Feedback kind="loading">Loading accounts…</Feedback>}
      {loadError && (
        <div>
          <Feedback kind="error">{loadError}</Feedback>
          <button className="secondary" onClick={() => setReload(value => value + 1)}>Try again</button>
        </div>
      )}
      {!loading && !loadError && accounts.length === 0 && (
        <section className="empty-panel">
          <h2>No accounts yet</h2>
          <p>Open an account before moving money.</p>
          <Link to="/#create-account">Open an account</Link>
        </section>
      )}
      {!loading && !loadError && accounts.length > 0 && (
        <div className="movement-columns">
          <section className="movement-form detail-panel" aria-label="Movement details">
            {!review ? (
              <form onSubmit={prepare} noValidate>
                <label htmlFor="movement-action">Action</label>
                <select id="movement-action" value={action} onChange={event => change(event.target.value as Action, sourceId)} disabled={saving}>
                  <option value="deposit">Deposit</option>
                  <option value="withdraw">Withdraw</option>
                  <option value="transfer">Transfer</option>
                </select>
                <label htmlFor="movement-source">{action === 'transfer' ? 'Source account' : 'Account'}</label>
                <select id="movement-source" value={sourceId} onChange={event => change(action, event.target.value)}
                  aria-required="true" aria-invalid={Boolean(fields.sourceAccountId)}
                  aria-describedby={fields.sourceAccountId ? 'source-error' : undefined} disabled={saving}>
                  <option value="">Choose an account</option>
                  {accounts.map(account => (
                    <option key={account.id} value={account.id} disabled={account.status !== 'ACTIVE'}>
                      {account.name} · •••• {account.id.slice(-4)} · {money(account.balance)} · {account.status}
                    </option>
                  ))}
                </select>
                {fields.sourceAccountId && <p id="source-error" className="field-error" role="alert">{fields.sourceAccountId}</p>}
                {action === 'transfer' && (
                  <>
                    <label htmlFor="movement-target">Target account</label>
                    <select id="movement-target" value={targetId} onChange={event => setTargetId(event.target.value)}
                      aria-required="true" aria-invalid={Boolean(fields.targetAccountId)}
                      aria-describedby={fields.targetAccountId ? 'target-error' : undefined} disabled={saving}>
                      <option value="">Choose another account</option>
                      {accounts.filter(account => account.id !== sourceId).map(account => (
                        <option key={account.id} value={account.id} disabled={account.status !== 'ACTIVE'}>
                          {account.name} · •••• {account.id.slice(-4)} · {money(account.balance)}
                        </option>
                      ))}
                    </select>
                    {fields.targetAccountId && <p id="target-error" className="field-error" role="alert">{fields.targetAccountId}</p>}
                  </>
                )}
                <label htmlFor="movement-amount">Amount (USD)</label>
                <input id="movement-amount" inputMode="decimal" value={amount} onChange={event => setAmount(event.target.value)}
                  aria-required="true" aria-invalid={Boolean(fields.amount)} disabled={saving}
                  aria-describedby={fields.amount ? 'amount-error' : 'amount-hint'} />
                {fields.amount ? <p id="amount-error" className="field-error" role="alert">{fields.amount}</p> : (
                  <p id="amount-hint" className="field-hint">Use dollars and cents. No rounding is applied.</p>
                )}
                <label htmlFor="movement-description">Description (optional)</label>
                <input id="movement-description" value={description} onChange={event => setDescription(event.target.value)}
                  maxLength={40} aria-invalid={Boolean(fields.description)} disabled={saving}
                  aria-describedby={fields.description ? 'description-error' : 'description-hint'} />
                {fields.description ? <p id="description-error" className="field-error" role="alert">{fields.description}</p> : (
                  <p id="description-hint" className="field-hint">Up to 40 characters.</p>
                )}
                {error && <Feedback kind="error">{error}</Feedback>}
                <button className="primary full-width" disabled={saving}>{saving ? 'Moving money…' : 'Review movement'}</button>
              </form>
            ) : (
              <div>
                <h2 ref={reviewHeading} tabIndex={-1}>Review your movement</h2>
                <dl className="session-details">
                  <div>
                    <dt>Action</dt>
                    <dd>{labels[action]}</dd>
                  </div>
                  <div>
                    <dt>{action === 'transfer' ? 'Source account' : 'Account'}</dt>
                    <dd>{source?.name} · •••• {sourceId.slice(-4)}</dd>
                  </div>
                  {action === 'transfer' && (
                    <div>
                      <dt>Target account</dt>
                      <dd>{target?.name} · •••• {targetId.slice(-4)}</dd>
                    </div>
                  )}
                  <div>
                    <dt>Amount</dt>
                    <dd>{money(amount.includes('.') ? amount.split('.')[0] + '.' + amount.split('.')[1].padEnd(2, '0') : amount + '.00')}</dd>
                  </div>
                  <div>
                    <dt>Description</dt>
                    <dd>{description || 'No description'}</dd>
                  </div>
                </dl>
                <p className="muted">Balances are checked again when you confirm. Transfers commit both accounts together.</p>
                <div className="movement-actions">
                  <button className="primary" onClick={confirm} disabled={saving}>{saving ? 'Moving money…' : 'Confirm movement'}</button>
                  <button className="secondary" onClick={() => setReview(false)} disabled={saving}>Edit details</button>
                </div>
              </div>
            )}
          </section>
          <aside className="movement-note detail-panel">
            <h2>Before you confirm</h2>
            <p>Only active accounts you own can move money.</p>
            <p>Withdrawals need sufficient funds and are limited to $50,000.00 per request, not per day.</p>
            <p>Transfers are between your own accounts. There is no separate transfer limit; funds and balance capacity apply.</p>
          </aside>
        </div>
      )}
    </div>
  );
}
