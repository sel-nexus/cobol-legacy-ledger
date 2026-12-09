import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import AccountsPage, { money } from './AccountsPage';
import AccountDetailPage from './AccountDetailPage';
import type { Account, Dashboard } from '../shared/types';

const account: Account = { id: '1234567890', name: 'Everyday checking', type: 'CHECKING', status: 'ACTIVE', balance: '1234.56', currency: 'USD', createdAt: '2026-04-02T12:00:00Z' };
const dashboard: Dashboard = { totalBalance: '1234.56', accountCount: 1, accounts: [account], recentActivity: [] };
/** Provide a real HTTP-shaped response at the component network boundary. */
function response(body: unknown, status = 200) { return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }); }
/** Mount both routes so account-link behavior is exercised. */
function mount(path = '/') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/" element={<AccountsPage />} />
        <Route path="/accounts/:id" element={<AccountDetailPage />} />
      </Routes>
    </MemoryRouter>,
  );
}
beforeEach(() => { vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response(dashboard))); });
afterEach(() => { vi.unstubAllGlobals(); });

it('renders persisted totals, masked accounts and navigates to response-derived details', async () => {
  vi.mocked(fetch).mockImplementation(async (url) => response(String(url).endsWith('/dashboard') ? dashboard : account));
  mount();
  expect(await screen.findByRole('region', { name: /^Balance overview$/ })).toHaveTextContent('$1,234.56');
  expect(screen.getByText(/Checking · •••• 7890/)).toBeVisible();
  await userEvent.click(screen.getByRole('link', { name: /Everyday checking/ }));
  expect(await screen.findByRole('heading', { name: /^Everyday checking$/ })).toBeVisible();
  expect(screen.getByRole('region', { name: /^Account balance$/ })).toHaveTextContent('$1,234.56');
  await userEvent.click(screen.getByRole('link', { name: /All accounts/ }));
  expect(await screen.findByRole('heading', { name: /^Your accounts$/ })).toBeVisible();
  expect(money('9999999999.99')).toBe('$9,999,999,999.99');
});
it('renders an empty owned dashboard and an actionable creation form', async () => {
  vi.mocked(fetch).mockResolvedValue(response({ totalBalance: '0.00', accountCount: 0, accounts: [], recentActivity: [] }));
  mount();
  expect(await screen.findByRole('heading', { name: /^No accounts yet$/ })).toBeVisible();
  expect(screen.getByRole('region', { name: /^Balance overview$/ })).toHaveTextContent('$0.00');
  expect(screen.getByRole('button', { name: /^Create account$/ })).toBeEnabled();
});
it('creates an account and refreshes authoritative totals with success navigation', async () => {
  const created: Account = { ...account, name: 'Travel fund', type: 'SAVINGS', balance: '0.00' };
  let saved = false;
  vi.mocked(fetch).mockImplementation(async (_url, options) => {
    if (options?.method === 'POST') { expect(JSON.parse(String(options.body))).toEqual({ name: 'Travel fund', type: 'SAVINGS' }); saved = true; return response(created, 201); }
    return response(saved ? { ...dashboard, accounts: [created], totalBalance: '0.00' } : dashboard);
  });
  mount();
  await screen.findByRole('button', { name: /^Create account$/ });
  await userEvent.type(screen.getByLabelText('Account name'), 'Travel fund');
  await userEvent.selectOptions(screen.getByLabelText('Account type'), 'SAVINGS');
  await userEvent.click(screen.getByRole('button', { name: /^Create account$/ }));
  expect(await screen.findByText('Travel fund is ready.')).toBeVisible();
  expect(await screen.findByRole('link', { name: /^View your new account$/ })).toHaveAttribute('href', '/accounts/1234567890');
  expect(screen.getByLabelText('Account name')).toHaveValue('');
});
it('rejects unsafe and empty names before network submission', async () => {
  mount();
  await screen.findByRole('button', { name: /^Create account$/ });
  await userEvent.click(screen.getByRole('button', { name: /^Create account$/ }));
  expect(screen.getByLabelText('Account name')).toHaveAttribute('aria-invalid', 'true');
  await userEvent.type(screen.getByLabelText('Account name'), '<script>');
  await userEvent.click(screen.getByRole('button', { name: /^Create account$/ }));
  expect(fetch).toHaveBeenCalledTimes(1);
});
it('shows server field errors and preserves the name for retry', async () => {
  vi.mocked(fetch).mockImplementation(async (_url, options) => options?.method === 'POST' ? response({ code: 'VALIDATION_ERROR', message: 'Check the highlighted fields.', errors: { name: 'Choose a safe name.' } }, 400) : response(dashboard));
  mount();
  await screen.findByRole('button', { name: /^Create account$/ });
  await userEvent.type(screen.getByLabelText('Account name'), 'Reserve');
  await userEvent.click(screen.getByRole('button', { name: /^Create account$/ }));
  expect(await screen.findByText('Choose a safe name.')).toBeVisible();
  expect(screen.getByLabelText('Account name')).toHaveValue('Reserve');
  expect(screen.getByRole('button', { name: /^Create account$/ })).toBeEnabled();
});
it('shows load failures and recovers through retry', async () => {
  vi.mocked(fetch).mockRejectedValueOnce(new Error('offline')).mockResolvedValue(response(dashboard));
  mount();
  expect(await screen.findByRole('alert')).toHaveTextContent('Unable to connect. Please try again.');
  await userEvent.click(screen.getByRole('button', { name: /^Try again$/ }));
  expect(await screen.findByRole('region', { name: /^Balance overview$/ })).toBeVisible();
});
it('shows loading without invented balances', () => {
  vi.mocked(fetch).mockReturnValue(new Promise(() => {}));
  mount();
  expect(screen.getByRole('status')).toHaveTextContent('Loading your accounts');
  expect(screen.queryByRole('region', { name: /^Balance overview$/ })).not.toBeInTheDocument();
});
it('disables duplicate creation while the request is pending', async () => {
  vi.mocked(fetch).mockImplementation((_url, options) => options?.method === 'POST' ? new Promise(() => {}) : Promise.resolve(response(dashboard)));
  mount();
  await screen.findByRole('button', { name: /^Create account$/ });
  await userEvent.type(screen.getByLabelText('Account name'), 'Reserve');
  await userEvent.click(screen.getByRole('button', { name: /^Create account$/ }));
  expect(screen.getByRole('button', { name: /^Opening account…$/ })).toBeDisabled();
});
it('shows the same unavailable detail state for a missing or foreign account', async () => {
  vi.mocked(fetch).mockResolvedValue(response({ code: 'NOT_FOUND', message: 'This account was not found.', errors: {} }, 404));
  mount('/accounts/missing');
  expect(await screen.findByRole('heading', { name: /^Account unavailable$/ })).toBeVisible();
  expect(screen.getByRole('alert')).toHaveTextContent('This account was not found.');
  expect(screen.getByRole('link', { name: /All accounts/ })).toHaveAttribute('href', '/');
});
