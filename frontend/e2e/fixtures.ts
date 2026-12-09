import { test as base, expect } from '@playwright/test';
import type { Page } from '@playwright/test';
import type { AuthResponse } from '../src/shared/types';

/** Capture browser errors before navigation and fail every journey on unexpected errors. */
export const test = base.extend<{ browserErrors: string[] }>({
  browserErrors: [async ({ page }, use) => {
    const errors: string[] = [];
    page.on('pageerror', (error) => errors.push(error.message));
    page.on('console', (message) => {
      if (message.type() === 'error') errors.push(message.text());
    });
    await use(errors);
    expect(errors, 'Unexpected browser errors').toEqual([]);
  }, { auto: true }],
});
export { expect };

/** Sign in through the actual form and return the backend-issued response for assertions. */
export async function signIn(page: Page): Promise<AuthResponse> {
  const email = process.env.E2E_DEMO_EMAIL || 'maya@example.com';
  const password = process.env.E2E_DEMO_PASSWORD || 'Riverbank-demo-2026';
  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password', { exact: true }).fill(password);
  const responsePromise = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/auth/login') && response.request().method() === 'POST');
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  const response = await responsePromise;
  expect(response.status()).toBe(200);
  const issued = await response.json() as AuthResponse;
  await expect(page.getByRole('heading', { name: `Welcome, ${issued.user.name}` })).toBeVisible();
  return issued;
}
