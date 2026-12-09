import { test, expect, signIn } from './fixtures';
import type { AuthResponse } from '../src/shared/types';

test('unsigned entry redirects, real sign-in survives reload, and sign-out revokes access', async ({ page, request }) => {
  await page.goto('/');
  await expect(page).toHaveURL(/\/login$/);
  const issued = await signIn(page);
  await expect(page.getByRole('region', { name: 'Authenticated customer' })).toContainText(issued.user.email);
  const me = await request.get('/api/v1/auth/me', { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(me.status()).toBe(200);
  expect(await me.json()).toEqual(issued.user);
  await page.reload();
  await expect(page.getByRole('heading', { name: `Welcome, ${issued.user.name}` })).toBeVisible();
  await page.getByRole('navigation', { name: 'Customer navigation' }).getByRole('link', { name: /^History$/ }).click();
  await expect(page.getByRole('heading', { name: /^History$/ })).toBeVisible();
  await page.getByRole('link', { name: /^Accounts$/ }).click();
  await expect(page.getByRole('heading', { name: /^Your accounts$/ })).toBeVisible();
  const logoutPromise = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/auth/logout') && response.request().method() === 'POST');
  await page.getByRole('button', { name: 'Sign out', exact: true }).click();
  expect((await logoutPromise).status()).toBe(204);
  await expect(page).toHaveURL(/\/login$/);
  expect(await page.evaluate(() => sessionStorage.getItem('modern-banking.session'))).toBeNull();
  const denied = await request.get('/api/v1/auth/me', { headers: { Authorization: `Bearer ${issued.token}` } });
  expect(denied.status()).toBe(401);
  expect(await denied.json()).toEqual({ code: 'UNAUTHORIZED', message: 'Sign in to continue.', errors: {} });
  await page.goBack();
  await expect(page).toHaveURL(/\/login$/);
});

test('invalid form is rejected locally and wrong credentials display the real API error', async ({ page, assertExpectedHttpError }) => {
  await page.goto('/login');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page.getByText('Enter a valid email address.')).toBeVisible();
  await page.getByLabel('Email address').fill('maya@example.com');
  await page.getByLabel('Password', { exact: true }).fill('wrong-password-2026');
  const responsePromise = page.waitForResponse((response) => response.url().endsWith('/api/v1/auth/login'));
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  const response = await responsePromise;
  expect(response.status()).toBe(401);
  const failure = await response.json();
  expect(failure).toEqual({ code: 'INVALID_CREDENTIALS', message: 'Email or password is incorrect.', errors: {} });
  await expect(page.getByRole('alert')).toHaveText(failure.message);
  await expect(page).toHaveURL(/\/login$/);
  expect(await page.evaluate(() => sessionStorage.length)).toBe(0);
  assertExpectedHttpError(response, '/api/v1/auth/login', 401);
});

test('real pending login disables the form and resolves to the backend-issued session', async ({ page }) => {
  await page.goto('/login');
  const email = process.env.E2E_DEMO_EMAIL || 'maya@example.com';
  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(process.env.E2E_DEMO_PASSWORD || 'Riverbank-demo-2026');
  let release!: () => void;
  let intercepted!: () => void;
  const gate = new Promise<void>(resolve => { release = resolve; });
  const pending = new Promise<void>(resolve => { intercepted = resolve; });
  await page.route('**/api/v1/auth/login', async route => {
    intercepted();
    await gate;
    await route.continue(); // Forward the actual request, without fabricating a response.
  });
  const login = page.waitForResponse(response => response.url().endsWith('/api/v1/auth/login')
    && response.request().method() === 'POST');
  try {
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();
    await pending;
    await expect(page.getByRole('status')).toHaveText('Checking your credentials…');
    await expect(page.getByRole('button', { name: 'Signing in…', exact: true })).toBeDisabled();
    await expect(page.getByLabel('Email address')).toBeDisabled();
    await expect(page.getByLabel('Password', { exact: true })).toBeDisabled();
    await expect(page.getByLabel('Try a demo customer')).toBeDisabled();
    await expect(page.locator('form')).toHaveAttribute('aria-busy', 'true');
    expect(await page.evaluate(() => sessionStorage.getItem('modern-banking.session'))).toBeNull();
  } finally { release(); }
  const response = await login;
  expect(response.status()).toBe(200);
  const issued = await response.json() as AuthResponse;
  expect(issued.user.email).toBe(email);
  expect(issued.token).toMatch(/^[A-Za-z0-9_-]{43}$/);
  await expect(page.getByRole('heading', { name: `Welcome, ${issued.user.name}`, exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Authenticated customer', exact: true })).toContainText(issued.user.email);
  await expect(page.getByText('Checking your credentials…', { exact: true })).toHaveCount(0);
  expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('modern-banking.session')!))).toEqual(issued);
});
