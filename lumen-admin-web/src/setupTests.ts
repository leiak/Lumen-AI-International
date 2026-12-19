/**
 * Vitest global setup. Loaded once before each test file via vitest.config.ts.
 * Registers @testing-library/jest-dom matchers (e.g. toBeInTheDocument).
 */
import '@testing-library/jest-dom/vitest';
import { configure } from '@testing-library/dom';

// 4.44：默认 1s 的 waitFor/findBy* 在并行负载下会先于 antd 渲染完成抛
// TestingLibraryElementError（4.43 全量出现过）。放宽到 15s，与全局 testTimeout 配套。
configure({ asyncUtilTimeout: 15000 });