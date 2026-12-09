import { randomUUID } from 'node:crypto';
import { test, expect, signIn } from './fixtures';
import type { Account, Dashboard, AuthResponse } from '../src/shared/types';
import { money } from '../src/accounts/AccountsPage';

/** Create and inspect accounts through real servers; the configured desktop/mobile projects run this journey. */
test('signup opens an empty dashboard, creates savings and persists details after refresh', async ({ page, request }) => {
  const email = `accounts-${randomUUID()}@example.com`;
  const password = 'Accounts-customer-2026';
  const signup = await request.post('/api/v1/auth/register', { data: { name: 'Avery Morgan', email, password } });
  expect(signup.status()).toBe(201);
  await page.goto('/login');
  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  const login = page.waitForResponse(result => result.url().endsWith('/api/v1/auth/login'));
  await page.getByRole('button', { name: /^Sign in$/ }).click();
  const issued = await (await login).json() as AuthResponse;
  await expect(page.getByRole('heading', { name: /^No accounts yet$/ })).toBeVisible();
  await page.getByRole('link', { name: /^Open an account$/ }).click();
  await page.getByRole('button', { name: /^Create account$/ }).click();
  await expect(page.getByLabel('Account name')).toHaveAttribute('aria-invalid', 'true');
  await page.getByLabel('Account name').fill('Weekend reserve');
  await page.getByLabel('Account type').selectOption('SAVINGS');
  const create = page.waitForResponse(result => result.url().endsWith('/api/v1/accounts') && result.request().method() === 'POST');
  await page.getByRole('button', { name: /^Create account$/ }).click();
  const result = await create;
  expect(result.status()).toBe(201);
  const account = await result.json() as Account;
  expect(account).toMatchObject({ name: 'Weekend reserve', type: 'SAVINGS', balance: '0.00', status: 'ACTIVE', currency: 'USD' });
  expect(account.id).toMatch(/^[0-9]{1,10}$/);
  await expect(page.getByText(`${account.name} is ready.`, { exact: true })).toBeVisible();
  await page.getByRole('link', { name: /^View your new account$/ }).click();
  await expect(page.getByRole('heading', { name: account.name })).toBeVisible();
  await expect(page.getByRole('region', { name: /^Account balance$/ })).toContainText('$0.00');
  await expect(page.getByText(`•••• ${account.id.slice(-4)}`, { exact: true })).toBeVisible();
  const detail = page.waitForResponse(response => response.url().endsWith(`/api/v1/accounts/${account.id}`));
  await page.reload();
  expect(await (await detail).json()).toEqual(account);
  await expect(page.getByRole('heading', { name: account.name })).toBeVisible();
  await page.getByRole('link', { name: /All accounts/ }).click();
  const dashboard = await request.get('/api/v1/dashboard', { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(dashboard.status()).toBe(200);
  expect(await dashboard.json()).toEqual({ totalBalance: '0.00', accountCount: 1, accounts: [account], recentActivity: [] });
  await expect(page.getByRole('region', { name: 'Account overview', exact: true }).getByRole('link', {
    name: `${account.name} Savings · •••• ${account.id.slice(-4)} ${money(account.balance)} ${account.status}`, exact: true,
  })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

/** Verify real demo seed rows remain consistent between collection, dashboard and details. */
test('demo login renders response-derived persisted accounts and protected detail navigation', async ({ page, request }) => {
  await page.goto('/login');
  const issued = await signIn(page);
  const response = await request.get('/api/v1/dashboard', { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(response.status()).toBe(200);
  const dashboard = await response.json() as Dashboard;
  expect(dashboard.accountCount).toBe(dashboard.accounts.length);
  expect(dashboard.accounts.length).toBeGreaterThan(0);
  const account = dashboard.accounts[0];
  const accountLink = page.getByRole('region', { name: 'Account overview', exact: true }).getByRole('link', {
    name: `${account.name} ${account.type === 'CHECKING' ? 'Checking' : 'Savings'} · •••• ${account.id.slice(-4)} ${money(account.balance)} ${account.status}`, exact: true,
  });
  await expect(accountLink).toHaveCount(1);
  await expect(accountLink).toHaveAccessibleName(`${account.name} ${account.type === 'CHECKING' ? 'Checking' : 'Savings'} · •••• ${account.id.slice(-4)} ${money(account.balance)} ${account.status}`);
  await accountLink.click();
  await expect(page.getByRole('heading', { name: account.name })).toBeVisible();
  await expect(page.getByText(`•••• ${account.id.slice(-4)}`, { exact: true })).toBeVisible();
  const detail = await request.get(`/api/v1/accounts/${account.id}`, { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(detail.status()).toBe(200);
  expect(await detail.json()).toEqual(account);
  await page.getByRole('button', { name: /^Sign out$/ }).click();
  await expect(page).toHaveURL(/\/login$/);
});

test('unsigned direct protected account entry redirects to sign-in', async ({ page }) => {
  // A fresh context enters the protected route first; no preceding login/logout journey.
  await page.goto('/accounts/1');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: 'Sign in to your portal', exact: true })).toBeVisible();
  expect(await page.evaluate(() => sessionStorage.getItem('modern-banking.session'))).toBeNull();
  await expect(page.getByRole('region', { name: 'Account balance', exact: true })).toHaveCount(0);
});

for (const entry of [
  { from: 'dashboard', action: 'withdraw', label: 'Withdraw' },
  { from: 'detail', action: 'deposit', label: 'Deposit' },
  { from: 'detail', action: 'transfer', label: 'Transfer' },
] as const) {
  test(`${entry.from} ${entry.label} link presets movement using real owned account content`, async ({ page }) => {
    await page.goto('/login');
    const dashboardResponse = page.waitForResponse(response => new URL(response.url()).pathname === '/api/v1/dashboard');
    await signIn(page);
    const response = await dashboardResponse;
    expect(response.status()).toBe(200);
    const dashboard = await response.json() as Dashboard;
    const active = dashboard.accounts.filter(account => account.status === 'ACTIVE');
    expect(active.length).toBeGreaterThan(1);
    const account = active[0];
    if (entry.from === 'detail') {
      const detailResponse = page.waitForResponse(result => new URL(result.url()).pathname === `/api/v1/accounts/${account.id}`);
      const accountName = `${account.name} ${account.type === 'CHECKING' ? 'Checking' : 'Savings'} · •••• ${account.id.slice(-4)} ${money(account.balance)} ${account.status}`;
      await page.getByRole('region', { name: 'Account overview', exact: true })
        .getByRole('link', { name: accountName, exact: true }).click();
      const detail = await detailResponse;
      expect(detail.status()).toBe(200);
      expect(await detail.json()).toEqual(account);
      await expect(page.getByRole('region', { name: 'Account balance', exact: true })).toContainText(money(account.balance));
    }
    const collectionResponse = page.waitForResponse(result => new URL(result.url()).pathname === '/api/v1/accounts'
      && result.request().method() === 'GET');
    await page.getByRole('navigation', { name: entry.from === 'detail' ? 'Account actions' : account.name + ' actions', exact: true })
      .getByRole('link', { name: entry.label, exact: true }).click();
    const collection = await collectionResponse;
    expect(collection.status()).toBe(200);
    const owned = await collection.json() as { items: Account[] };
    const source = owned.items.find(item => item.id === account.id);
    expect(source).toBeDefined();
    await expect(page).toHaveURL(new RegExp(`/movement\\?accountId=${account.id}&action=${entry.action}$`));
    const details = page.getByRole('region', { name: 'Movement details', exact: true });
    await expect(details.getByLabel('Action', { exact: true })).toHaveValue(entry.action);
    const selection = details.getByLabel(entry.action === 'transfer' ? 'Source account' : 'Account', { exact: true });
    await expect(selection).toHaveValue(account.id);
    await expect(selection.locator('option:checked')).toHaveText(`${source!.name} · •••• ${source!.id.slice(-4)} · ${money(source!.balance)} · ${source!.status}`);
    if (entry.action === 'transfer') {
      const target = owned.items.find(item => item.id !== account.id && item.status === 'ACTIVE');
      expect(target).toBeDefined();
      await expect(details.getByLabel('Target account', { exact: true }).getByRole('option', {
        name: `${target!.name} · •••• ${target!.id.slice(-4)} · ${money(target!.balance)}`, exact: true,
      })).toBeEnabled();
    }
  });
}
