import { randomUUID } from 'node:crypto';
import { test, expect, signIn } from './fixtures';
import type { Account, Dashboard, AuthResponse } from '../src/shared/types';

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
  await expect(page.getByRole('link', { name: new RegExp(account.name) })).toBeVisible();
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
  await page.getByRole('link', { name: new RegExp(account.name) }).click();
  await expect(page.getByRole('heading', { name: account.name })).toBeVisible();
  await expect(page.getByText(`•••• ${account.id.slice(-4)}`, { exact: true })).toBeVisible();
  const detail = await request.get(`/api/v1/accounts/${account.id}`, { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(detail.status()).toBe(200);
  expect(await detail.json()).toEqual(account);
  await page.getByRole('button', { name: /^Sign out$/ }).click();
  await page.goto(`/accounts/${account.id}`);
  await expect(page).toHaveURL(/\/login$/);
});
