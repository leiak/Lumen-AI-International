import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
import path from 'node:path';

// Vitest configuration for lumen-admin-web.
// Reuses the Vite React plugin so JSX/TSX files are transformed the same way
// during tests as in dev/build. The `@` alias mirrors vite.config.ts.
export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  test: {
    globals: true,
    environment: 'jsdom',
    setupFiles: ['./src/setupTests.ts'],
    css: false,
    // 4.44 超时假红治理：antd/ProTable 重用例在并行负载下会超过 vitest 默认 5s；
    // 显式写在 it() 第三参数上的超时不受这里影响，见 6 个重用例文件（统一 180000）。
    testTimeout: 120000,
    hookTimeout: 60000,
    teardownTimeout: 30000,
    maxWorkers: 2,
    minWorkers: 1,
    include: ['src/**/*.{test,spec}.{ts,tsx}'],
    exclude: ['node_modules', 'dist'],
    coverage: {
      provider: 'v8',
      reporter: ['text', 'html'],
      include: ['src/**/*.{ts,tsx}'],
      exclude: [
        'src/**/*.{test,spec}.{ts,tsx}',
        'src/setupTests.ts',
        'src/main.tsx',
        'src/**/types.ts',
      ],
    },
  },
});