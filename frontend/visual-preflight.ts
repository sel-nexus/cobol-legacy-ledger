import { chromium } from '@playwright/test';
import { mkdir, writeFile } from 'node:fs/promises';

/** Capture representative real pages, semantics, fonts and layout without replacing journey tests. */
async function capture() {
  const browser = await chromium.launch({ channel: 'chromium' });
  const root = 'visual-evidence';
  await mkdir(root, { recursive: true });
  const evidence: unknown[] = [];
  for (const [name, width, height] of [['desktop', 1440, 1000], ['tablet', 820, 1180], ['mobile', 390, 844]] as const) {
    const page = await browser.newPage({ viewport: { width, height } });
    const base = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:5173';
    await page.goto(base + '/login');
    for (const state of ['login', 'dashboard', 'empty', 'error'] as const) {
      if (state === 'dashboard') {
        await page.getByLabel('Try a demo customer').selectOption('maya@example.com');
        await page.getByRole('button', { name: /^Sign in$/ }).click();
        try {
          await page.getByRole('heading', { name: /^Your accounts$/ }).waitFor();
        } catch (error) {
          await page.screenshot({ path: `${root}/${name}-login-failure.png`, fullPage: true });
          await writeFile(`${root}/failure.txt`, await page.locator('body').innerText());
          throw error;
        }
      }
      if (state === 'empty') {
        await page.getByRole('navigation', { name: 'Customer navigation' }).getByRole('link', { name: /^History$/ }).click();
        await page.getByLabel('Description or reference').fill('no-match-visual-preflight');
        await page.getByRole('button', { name: /^Apply filters$/ }).click();
        await page.getByRole('heading', { name: /^No movements found$/ }).waitFor();
      }
      if (state === 'error') {
        await page.getByLabel('From date (UTC)').fill('2026-12-10');
        await page.getByLabel('To date (UTC)').fill('2026-12-01');
        await page.getByRole('button', { name: /^Apply filters$/ }).click();
        await page.getByRole('alert').first().waitFor();
      }
      await page.evaluate(() => document.fonts.ready);
      const layout = await page.evaluate(() => ({
        font: getComputedStyle(document.body).fontFamily,
        fonts: [...document.fonts].map(font => ({ family: font.family, status: font.status })),
        overflow: document.documentElement.scrollWidth > innerWidth,
      }));
      const screenshot = `${root}/${name}-${state}.png`;
      await page.screenshot({ path: screenshot, fullPage: true });
      evidence.push({ name, state, screenshot, layout, accessibility: await page.locator('body').ariaSnapshot(), html: await page.content() });
    }
    await page.close();
  }
  await writeFile(`${root}/preflight.json`, JSON.stringify(evidence, null, 2));
  await browser.close();
}
await capture();
