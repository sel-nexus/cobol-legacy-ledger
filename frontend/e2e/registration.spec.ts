import { randomUUID } from 'node:crypto';
import { test, expect } from './fixtures';
import type { AuthResponse, User } from '../src/shared/types';

/** Verify signup and explicit sign-in using actual server responses and persisted credentials. */
test('registers from login and restores the functional customer portal', async ({ page, request }) => {
  const email = `signup-${randomUUID()}@example.com`;
  const password = 'New-customer-2026';
  await page.goto('/login');
  await page.getByRole('link', { name: 'Create your profile' }).click();
  await expect(page.getByRole('heading', { name: 'Create your profile' })).toBeVisible();
  await page.getByRole('button', { name: /^Create profile$/ }).click();
  await expect(page.getByLabel('Full name')).toHaveAttribute('aria-invalid', 'true');
  await expect(page.getByLabel('Email address')).toHaveAttribute('aria-invalid', 'true');
  await expect(page.getByLabel('Password')).toHaveAttribute('aria-invalid', 'true');
  await page.getByLabel('Full name').fill('Nora Reed');
  await page.getByLabel('Email address').fill(email.toUpperCase());
  await page.getByLabel('Password').fill(password);
  const registration = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/auth/register') && response.request().method() === 'POST');
  await page.getByRole('button', { name: /^Create profile$/ }).click();
  const response = await registration;
  expect(response.status()).toBe(201);
  const created = await response.json() as User;
  expect(created).toEqual({ id: expect.any(String), name: 'Nora Reed', email });
  expect(Object.keys(created).sort()).toEqual(['email', 'id', 'name']);
  await expect(page.getByRole('status')).toHaveText(`Your profile is ready, ${created.name}.`);
  await expect(page.getByText(`Registered as ${created.email}. Sign in with your new credentials to continue.`)).toBeVisible();
  expect(await page.evaluate(() => sessionStorage.getItem('modern-banking.session'))).toBeNull();
  // Real HTTP duplicate coverage avoids an expected browser network console error; component tests cover its UI.
  const duplicate = await request.post('/api/v1/auth/register', {
    data: { name: 'Replacement', email: email.toUpperCase(), password: 'Different-password-2026' },
  });
  expect(duplicate.status()).toBe(409);
  expect(await duplicate.json()).toMatchObject({ code: 'DUPLICATE_EMAIL', errors: { email: expect.any(String) } });
  await page.getByRole('link', { name: 'Continue to sign in' }).click();
  await page.getByLabel('Email address').fill(created.email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  const login = page.waitForResponse((result) => result.url().endsWith('/api/v1/auth/login'));
  await page.getByRole('button', { name: /^Sign in$/ }).click();
  const loginResponse = await login;
  expect(loginResponse.status()).toBe(200);
  const issued = await loginResponse.json() as AuthResponse;
  expect(issued.user).toEqual(created);
  await expect(page.getByRole('heading', { name: `Welcome, ${created.name}` })).toBeVisible();
  await expect(page.getByText(created.email, { exact: true })).toBeVisible();
  await expect(page.getByRole('heading', { name: /^Your accounts$/ })).toBeVisible();
  await expect(page.getByRole('heading', { name: /^No accounts yet$/ })).toBeVisible();
  const dashboard = await request.get('/api/v1/dashboard', { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(dashboard.status()).toBe(200);
  expect(await dashboard.json()).toEqual({ totalBalance: '0.00', accountCount: 0, accounts: [], recentActivity: [] });
  const identity = page.waitForResponse((result) => result.url().endsWith('/api/v1/auth/me'));
  await page.reload();
  const me = await identity;
  expect(me.status()).toBe(200);
  expect(await me.json()).toEqual(created);
  await expect(page.getByRole('heading', { name: `Welcome, ${created.name}` })).toBeVisible();
  await page.getByRole('button', { name: /^Sign out$/ }).click();
  await expect(page.getByRole('heading', { name: 'Sign in to your portal' })).toBeVisible();
});

/** Reject unsafe signup fields locally and preserve a reachable sign-in return path. */
test('shows invalid signup feedback and returns to sign-in', async ({ page }) => {
  await page.goto('/login');
  await page.getByRole('link', { name: 'Create your profile' }).click();
  await page.getByLabel('Full name').fill('<script>alert(1)</script>');
  await page.getByLabel('Email address').fill('invalid');
  await page.getByLabel('Password').fill('short');
  await page.getByRole('button', { name: /^Create profile$/ }).click();
  await expect(page.getByRole('alert')).toHaveCount(3);
  await expect(page.getByLabel('Full name')).toHaveAttribute('aria-invalid', 'true');
  await page.getByRole('link', { name: /^Sign in$/ }).click();
  await expect(page.getByRole('heading', { name: 'Sign in to your portal' })).toBeVisible();
});
