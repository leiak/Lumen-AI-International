// `vitest/config` re-exports vite's defineConfig with the `test` key typed,
// so the Vitest block below type-checks under `tsc -b`.
import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: { port: 5174, proxy: { '/api': { target: 'http://localhost:8080', changeOrigin: true } } },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: './src/test-setup.ts',
    // 4.49 超时治理（仿 4.44 admin-web）：全量不再靠人工比对基线判假红。
    testTimeout: 120000,
    hookTimeout: 60000,
    teardownTimeout: 30000,
    maxWorkers: 2,
    minWorkers: 1,
  },
});