import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';
import type {} from 'vitest/config';

/** Configure an environment-driven development proxy and isolated component tests. */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  return {
    plugins: [react()],
    build: { assetsInlineLimit: 0 },
    server: {
      port: Number(env.VITE_DEV_PORT || 5173),
      strictPort: true,
      proxy: { '/api': { target: env.API_PROXY_TARGET || 'http://localhost:8080', changeOrigin: true } },
    },
    test: {
      environment: 'jsdom', setupFiles: ['./src/test/setup.ts'],
      include: ['src/**/*.test.ts', 'src/**/*.test.tsx'], restoreMocks: true,
    },
  };
});
