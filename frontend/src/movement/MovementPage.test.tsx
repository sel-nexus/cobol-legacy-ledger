import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, it, expect, vi } from 'vitest';
import MovementPage from './MovementPage';
import type { Account } from '../shared/types';

const accounts: Account[] = [
  { id: '101', name: 'Everyday', type: 'CHECKING', status: 'ACTIVE', balance: '100.00', currency: 'USD', createdAt: '2026-01-01T00:00:00Z' },
  { id: '102', name: 'Reserve', type: 'SAVINGS', status: 'ACTIVE', balance: '20.00', currency: 'USD', createdAt: '2026-01-01T00:00:00Z' },
];
/** Return a network response for the real shared API client. */
function response(body: unknown, status = 200) { return new Response(JSON.stringify(body), { status }); }
/** Mount the actual page with URL-preset action and account. */
function mount(query = '?accountId=101&action=deposit') {
  render(
    <MemoryRouter initialEntries={['/movement' + query]}>
      <MovementPage />
    </MemoryRouter>,
  );
}
/** Complete a visible review without yet sending a financial request. */
async function review(amount = '10.25') {
  const user = userEvent.setup();
  await screen.findByLabelText('Amount (USD)');
  if (amount) await user.type(screen.getByLabelText('Amount (USD)'), amount);
  await user.click(screen.getByRole('button', { name: /^Review movement$/ }));
  return user;
}

describe('MovementPage', () => {
  it.each(['deposit', 'withdraw'])('reviews and confirms %s using server balance then clears feedback', async action => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ items: accounts }))
      .mockResolvedValueOnce(response({ id: 'movement-id', type: action === 'deposit' ? 'DEPOSIT' : 'WITHDRAWAL',
        amount: '10.25', accountId: '101', balanceAfter: '89.75', description: '', createdAt: '2026-01-02T00:00:00Z' }, 201))
      .mockResolvedValue(response({ items: accounts }));
    mount('?accountId=101&action=' + action);
    const user = await review();
    expect(screen.getByRole('heading', { name: /^Review your movement$/ })).toHaveFocus();
    expect(fetch).toHaveBeenCalledTimes(1);
    await user.click(screen.getByRole('button', { name: /^Confirm movement$/ }));
    expect(await screen.findByRole('region', { name: /^Movement confirmation$/ })).toHaveTextContent('$89.75');
    expect(fetch.mock.calls[1][0]).toBe('/api/v1/accounts/101/' + action);
    expect(JSON.parse(fetch.mock.calls[1][1]?.body as string)).toEqual({ amount: '10.25', description: '' });
    await user.click(screen.getByRole('button', { name: /^Clear confirmation$/ }));
    expect(screen.queryByRole('region', { name: /^Movement confirmation$/ })).not.toBeInTheDocument();
  });
  it('confirms own-account transfer and renders both authoritative balances and reference', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ items: accounts }))
      .mockResolvedValueOnce(response({ reference: 'transfer-ref', sourceBalance: '90.00', targetBalance: '30.00' }, 201))
      .mockResolvedValue(response({ items: accounts }));
    mount('?accountId=101&action=transfer');
    const user = userEvent.setup();
    await screen.findByLabelText('Target account');
    await user.selectOptions(screen.getByLabelText('Target account'), '102');
    await user.type(screen.getByLabelText('Amount (USD)'), '10');
    await user.type(screen.getByLabelText('Description (optional)'), 'Savings');
    await user.click(screen.getByRole('button', { name: /^Review movement$/ }));
    await user.click(screen.getByRole('button', { name: /^Edit details$/ }));
    expect(screen.getByLabelText('Amount (USD)')).toHaveValue('10');
    await user.click(screen.getByRole('button', { name: /^Review movement$/ }));
    await user.click(screen.getByRole('button', { name: /^Confirm movement$/ }));
    const result = await screen.findByRole('region', { name: /^Movement confirmation$/ });
    expect(result).toHaveTextContent('transfer-ref'); expect(result).toHaveTextContent('$90.00'); expect(result).toHaveTextContent('$30.00');
    expect(JSON.parse(fetch.mock.calls[1][1]?.body as string)).toEqual({ sourceAccountId: '101', targetAccountId: '102', amount: '10', description: 'Savings' });
  });
  it('keeps pending confirmation disabled and displays server rejection without success or balance mutation', async () => {
    let resolve!: (value: Response) => void;
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ items: accounts }))
      .mockImplementationOnce(() => new Promise<Response>(done => { resolve = done; }));
    mount('?accountId=101&action=withdraw');
    const user = await review('50001');
    await user.click(screen.getByRole('button', { name: /^Confirm movement$/ }));
    expect(screen.getByRole('button', { name: /Moving money/ })).toBeDisabled();
    resolve(response({ code: 'INSUFFICIENT_FUNDS', message: 'Insufficient funds.', errors: {} }, 409));
    expect(await screen.findByRole('alert')).toHaveTextContent('Insufficient funds. No movement was completed.');
    expect(screen.queryByRole('region', { name: /^Movement confirmation$/ })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Amount (USD)')).toHaveValue('50001');
  });
  it.each(['0', '-0.00', '-1', '1.001', '10000000000', '1e2', ''])('rejects invalid amount %s before a network mutation', async amount => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ items: accounts }));
    mount(); const user = await review(amount);
    expect(screen.getByLabelText('Amount (USD)')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.queryByRole('button', { name: /^Confirm movement$/ })).not.toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(1);
    await user.clear(screen.getByLabelText('Amount (USD)'));
  });
  it('validates missing source target and unsafe text, and excludes inactive accounts', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(response({ items: [...accounts, { ...accounts[1], id: '103', status: 'FROZEN' }] }));
    mount('?action=transfer'); const user = await review('1');
    expect(screen.getByLabelText('Source account')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Target account')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByRole('option', { name: /FROZEN/ })).toBeDisabled();
    await user.selectOptions(screen.getByLabelText('Source account'), '101');
    await user.selectOptions(screen.getByLabelText('Target account'), '102');
    await user.type(screen.getByLabelText('Description (optional)'), '<b>');
    await user.click(screen.getByRole('button', { name: /^Review movement$/ }));
    expect(screen.getByLabelText('Description (optional)')).toHaveAttribute('aria-invalid', 'true');
  });
  it('reports uncertain network outcomes without claiming rollback or encouraging blind retry', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(response({ items: accounts }))
      .mockRejectedValueOnce(new TypeError('Network lost'));
    mount(); const user = await review('1');
    await user.click(screen.getByRole('button', { name: /^Confirm movement$/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('outcome is unknown');
    expect(screen.getByRole('alert')).not.toHaveTextContent('No movement was completed');
  });
  it('shows account loading failure retry and empty states', async () => {
    let resolve!: (value: Response) => void;
    vi.spyOn(globalThis, 'fetch').mockImplementationOnce(() => new Promise<Response>(done => { resolve = done; }))
      .mockResolvedValueOnce(response({ items: [] }));
    mount(); expect(screen.getByRole('status')).toHaveTextContent('Loading accounts');
    resolve(response({ code: 'ERROR', message: 'Accounts unavailable.', errors: {} }, 500));
    expect(await screen.findByRole('alert')).toHaveTextContent('Accounts unavailable.');
    await userEvent.setup().click(screen.getByRole('button', { name: /^Try again$/ }));
    expect(await screen.findByRole('heading', { name: /^No accounts yet$/ })).toBeVisible();
    await waitFor(() => expect(screen.getByRole('link', { name: /^Open an account$/ })).toHaveAttribute('href', '/#create-account'));
  });
});
