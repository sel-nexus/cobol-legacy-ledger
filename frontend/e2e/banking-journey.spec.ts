import { test, expect, signIn } from './fixtures';
import type { Dashboard, HistoryResponse } from '../src/shared/types';
import { money } from '../src/accounts/AccountsPage';

/** Confirm seeded persisted identity, balances and ledger remain coherent across navigation. */
test('connects customer accounts details and history across a persisted session', async ({ page }) => {
  await page.goto('/login');
  await signIn(page);
  const dashboardResponse = await page.request.get('/api/v1/dashboard', {
    headers: { Authorization: 'Bearer ' + await page.evaluate(() => JSON.parse(sessionStorage.getItem('modern-banking.session')!).token) },
  });
  expect(dashboardResponse.status()).toBe(200);
  const dashboard = await dashboardResponse.json() as Dashboard;
  expect(dashboard.accountCount).toBeGreaterThan(0);
  const account = dashboard.accounts[0];
  const accountName = `${account.name} ${account.type === 'CHECKING' ? 'Checking' : 'Savings'} · •••• ${account.id.slice(-4)} ${money(account.balance)} ${account.status}`;
  const detailResponse = page.waitForResponse(response => new URL(response.url()).pathname === `/api/v1/accounts/${account.id}`);
  await page.getByRole('region', { name: 'Account overview', exact: true })
    .getByRole('link', { name: accountName, exact: true }).click();
  const detail = await detailResponse;
  expect(detail.status()).toBe(200);
  expect(await detail.json()).toEqual(account);
  await expect(page.getByRole('heading', { name: account.name })).toBeVisible();
  const historyResponse = page.waitForResponse(response => new URL(response.url()).pathname === '/api/v1/history'
    && new URL(response.url()).searchParams.get('accountId') === account.id);
  await page.getByRole('main').getByRole('link', { name: 'View account history', exact: true }).click();
  const historyResult = await historyResponse;
  expect(historyResult.status()).toBe(200);
  const history = await historyResult.json() as HistoryResponse;
  expect(history.items.every(item => item.accountId === account.id)).toBe(true);
  await expect(page.getByRole('region', { name: 'History results', exact: true }).getByRole('status'))
    .toHaveText(`${history.total} ${history.total === 1 ? 'movement' : 'movements'} found`);
  await expect(page.getByLabel('Account')).toHaveValue(account.id);
  await page.reload();
  await expect(page.getByLabel('Account')).toHaveValue(account.id);
  await page.getByRole('navigation', { name: 'Customer navigation' }).getByRole('link', { name: /^Accounts$/ }).click();
  await expect(page.getByRole('heading', { name: /^Your accounts$/ })).toBeVisible();
  await page.getByRole('button', { name: /^Sign out$/ }).click();
  await expect(page.getByRole('button', { name: /^Sign in$/ })).toBeVisible();
});
