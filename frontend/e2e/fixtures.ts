import { test as base, expect } from '@playwright/test';
import type { Page, Response } from '@playwright/test';
import type { AuthResponse } from '../src/shared/types';

/** Capture browser errors before navigation and fail every journey on unexpected errors. */
export const test = base.extend<{
  browserErrors: string[];
  expectedHttpErrors: Response[];
  assertExpectedHttpError: (response: Response, path: string, status: 401 | 409) => void;
}>({
  expectedHttpErrors: async ({}, use) => { await use([]); },
  assertExpectedHttpError: async ({ page, expectedHttpErrors }, use) => {
    await use((response, path, status) => {
      expect(response.url()).toBe(new URL(path, page.url()).href);
      expect(response.request().method()).toBe('POST');
      expect(response.status()).toBe(status);
      expect(expectedHttpErrors).not.toContain(response);
      expectedHttpErrors.push(response);
    });
  },
  browserErrors: [async ({ page, expectedHttpErrors }, use) => {
    const errors: string[] = [];
    const responses = new Set<Response>();
    const consoleErrors: { text: string; url: string }[] = [];
    page.on('response', response => responses.add(response));
    page.on('pageerror', (error) => errors.push(error.message));
    page.on('console', (message) => {
      if (message.type() === 'error') consoleErrors.push({ text: message.text(), url: message.location().url });
    });
    await use(errors);
    // Only a single browser resource diagnostic may match each explicitly asserted
    // real rejection. JS errors, other URLs/statuses and duplicate diagnostics fail.
    const unmatched = [...expectedHttpErrors];
    for (const message of consoleErrors) {
      const index = unmatched.findIndex(response => responses.has(response)
        && message.url === response.url()
        && new RegExp(`^Failed to load resource: the server responded with a status of ${response.status()} \\([^\\r\\n]*\\)$`).test(message.text));
      if (index === -1) errors.push(`${message.url}: ${message.text}`);
      else unmatched.splice(index, 1);
    }
    for (const response of expectedHttpErrors) {
      expect(responses.has(response), 'Expected rejection must be an observed browser response').toBe(true);
    }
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
