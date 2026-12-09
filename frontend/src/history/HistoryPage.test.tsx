import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import HistoryPage from './HistoryPage';
import AccountsPage from '../accounts/AccountsPage';
import type { Account, HistoryResponse } from '../shared/types';
const account: Account = { id: '1234567890', name: 'Everyday', type: 'CHECKING', status: 'ACTIVE', balance: '12.34', currency: 'USD', createdAt: '2026-04-01T00:00:00Z' };
const history: HistoryResponse = { items: [{ id: 'row-1', reference: 'reference-1', accountId: account.id, type: 'DEPOSIT', amount: '12.34', balanceAfter: '12.34', description: 'Salary', createdAt: '2026-04-01T12:00:00Z' }], total: 1, page: 0, size: 20 };
/** Expose navigation state as a user-shareable URL in component tests. */
function Location() { return <output aria-label="Current URL">{useLocation().search}</output>; }
/** Mount history with a refresh-equivalent initial URL. */
function mount(path = '/history') { return render(<MemoryRouter initialEntries={[path]}><HistoryPage /><Location /></MemoryRouter>); }
/** Return a real HTTP-shaped component mock, not an E2E route interception. */
function response(body: unknown, status = 200) { return new Response(JSON.stringify(body), { status }); }
beforeEach(() => { vi.stubGlobal('fetch', vi.fn().mockImplementation(async url => response(String(url).endsWith('/accounts') ? { items: [account] } : history))); });
afterEach(() => vi.unstubAllGlobals());
it('renders server history, masked account names and exact amounts', async () => {
  mount();
  expect(await screen.findByText('Salary')).toBeVisible();
  const ledger = screen.getByRole('region', { name: /^Movement ledger$/ });
  expect(ledger).toHaveTextContent('+$12.34'); expect(ledger).toHaveTextContent('Everyday · •••• 7890');
  expect(screen.getByText('Reference: reference-1')).toBeVisible();
  expect(screen.getByRole('button', { name: /^Next page$/ })).toBeDisabled();
});
it('restores every filter from a URL and sends applied filters with page reset', async () => {
  mount('/history?accountId=1234567890&q=Salary&type=DEPOSIT&from=2026-04-01&to=2026-04-02&page=2&size=5');
  await screen.findByText('Salary');
  expect(screen.getByLabelText('Description or reference')).toHaveValue('Salary');
  expect(screen.getByLabelText('Account')).toHaveValue(account.id);
  expect(screen.getByLabelText('Movement type')).toHaveValue('DEPOSIT');
  expect(screen.getByLabelText('From date (UTC)')).toHaveValue('2026-04-01');
  expect(screen.getByLabelText('To date (UTC)')).toHaveValue('2026-04-02');
  expect(screen.getByLabelText('Rows per page')).toHaveValue('5');
  await userEvent.clear(screen.getByLabelText('Description or reference'));
  await userEvent.type(screen.getByLabelText('Description or reference'), '100%_!');
  await userEvent.selectOptions(screen.getByLabelText('Movement type'), 'WITHDRAWAL');
  await userEvent.click(screen.getByRole('button', { name: /^Apply filters$/ }));
  await waitFor(() => expect(screen.getByLabelText('Current URL')).toHaveTextContent('page=0'));
  const query = new URLSearchParams(screen.getByLabelText('Current URL').textContent || '');
  expect(Object.fromEntries(query)).toEqual({ accountId: account.id, q: '100%_!', type: 'WITHDRAWAL', from: '2026-04-01', to: '2026-04-02', size: '5', page: '0' });
  await userEvent.click(screen.getByRole('button', { name: /^Clear filters$/ }));
  expect(screen.getByLabelText('Description or reference')).toHaveValue('');
  expect(screen.getByLabelText('Current URL')).toHaveTextContent('');
});
it('paginates server totals while retaining applied search', async () => {
  vi.mocked(fetch).mockImplementation(async url => {
    if (String(url).endsWith('/accounts')) return response({ items: [account] });
    const page = Number(new URL(String(url), 'http://local').searchParams.get('page') || 0);
    return response({ ...history, total: 11, size: 5, page });
  });
  mount('/history?q=Salary&size=5'); await screen.findByText('Salary');
  expect(screen.getByRole('button', { name: /^Previous page$/ })).toBeDisabled();
  await userEvent.click(screen.getByRole('button', { name: /^Next page$/ }));
  expect(await screen.findByText('Page 2 of 3')).toBeVisible();
  expect(screen.getByLabelText('Current URL')).toHaveTextContent('q=Salary&size=5&page=1');
  await userEvent.click(screen.getByRole('button', { name: /^Previous page$/ }));
  expect(await screen.findByText('Page 1 of 3')).toBeVisible();
});
it('renders empty results without fabricating activity', async () => {
  vi.mocked(fetch).mockImplementation(async url => response(String(url).endsWith('/accounts') ? { items: [] } : { items: [], total: 0, page: 0, size: 20 }));
  mount(); expect(await screen.findByRole('heading', { name: /^No movements found$/ })).toBeVisible();
  expect(screen.queryByRole('table')).not.toBeInTheDocument();
});
it('shows loading without stale results', () => {
  vi.mocked(fetch).mockReturnValue(new Promise(() => {})); mount();
  expect(screen.getByText('Loading history…')).toHaveAttribute('role', 'status');
  expect(screen.queryByRole('table')).not.toBeInTheDocument();
});
it('reports errors and retries the same URL', async () => {
  vi.mocked(fetch).mockImplementation(async url => {
    if (String(url).endsWith('/accounts')) return response({ items: [account] });
    return response({ code: 'VALIDATION_ERROR', message: 'Invalid history dates.', errors: {} }, 400);
  });
  mount('/history?from=bad'); expect(await screen.findByRole('alert')).toHaveTextContent('Invalid history dates.');
  vi.mocked(fetch).mockImplementation(async url => response(String(url).endsWith('/accounts') ? { items: [account] } : history));
  await userEvent.click(screen.getByRole('button', { name: /^Try again$/ }));
  expect(await screen.findByText('Salary')).toBeVisible(); expect(screen.getByLabelText('Current URL')).toHaveTextContent('from=bad');
});
it('rejects reversed dates with a field-addressable error before applying', async () => {
  mount('/history?from=2026-04-02&to=2026-04-01'); await screen.findByText('Salary');
  await userEvent.click(screen.getByRole('button', { name: /^Apply filters$/ }));
  expect(screen.getByRole('alert')).toHaveTextContent('End date must be on or after start date.');
  expect(screen.getByLabelText('To date (UTC)')).toHaveAttribute('aria-invalid', 'true');
  expect(fetch).toHaveBeenCalledTimes(2);
});
it('renders markup-like history as text and meaningful recent dashboard activity', async () => {
  const item = { ...history.items[0], description: '<img src=x onerror=alert(1)>' };
  vi.mocked(fetch).mockResolvedValue(response({ totalBalance: '12.34', accountCount: 1, accounts: [account], recentActivity: [item] }));
  render(<MemoryRouter><AccountsPage /></MemoryRouter>);
  const recent = await screen.findByRole('region', { name: /^Recent activity$/ });
  expect(recent).toHaveTextContent(item.description); expect(recent).toHaveTextContent('+$12.34');
  expect(within(recent).getByRole('link', { name: /Everyday/ })).toHaveAttribute('href', '/history?accountId=1234567890');
  expect(within(recent).getByRole('link', { name: /^View all history$/ })).toHaveAttribute('href', '/history');
  expect(recent.querySelector('img')).toBeNull();
});
