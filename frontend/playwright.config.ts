import { defineConfig, devices } from '@playwright/test';
import { loadEnv } from 'vite';

const env = { ...loadEnv('development', process.cwd(), ''), ...process.env };
const baseURL = env.E2E_BASE_URL || 'http://localhost:5173';
const apiURL = env.E2E_API_URL || 'http://localhost:8080';

/** Start both independent tiers and test the real customer portal on desktop and mobile. */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  use: { baseURL, channel: 'chromium', trace: 'retain-on-failure', screenshot: 'only-on-failure' },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } },
  ],
  webServer: [
    {
      command: env.E2E_BACKEND_COMMAND || 'mvn -f ../backend/pom.xml spring-boot:run',
      url: `${apiURL}/api/health`,
      reuseExistingServer: !process.env.CI,
      timeout: 120_000,
      env: { SEED_ON_STARTUP: 'true', ...Object.fromEntries(Object.entries(env).filter((entry): entry is [string, string] => typeof entry[1] === 'string')) },
    },
    {
      command: `node node_modules/vite/bin/vite.js --host 0.0.0.0 --port ${new URL(baseURL).port || '5173'}`,
      url: baseURL,
      reuseExistingServer: !process.env.CI,
      timeout: 30_000,
      env: { API_PROXY_TARGET: apiURL },
    },
  ],
});
