/**
 * 4.44 — 超时治理配置契约。
 *
 * 把「全量不能靠人工比对基线判假红」钉成可回归检查：
 *   - vitest.config.ts 必须有足够的全局 testTimeout / hookTimeout 与受限并发；
 *   - setupTests.ts 必须放宽 Testing Library 的 asyncUtilTimeout（waitFor/findBy* 默认值）；
 *   - 6 个历史重用例文件的显式 per-test timeout 必须 >= 180000
 *     （配置文件与 --testTimeout 都盖不住 it() 第三参数）。
 *
 * 读源码文本而不是 import 配置：避免测试环境复用同一份配置导致「自证」。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import path from 'node:path';

const root = process.cwd();
const read = (rel: string) => readFileSync(path.join(root, rel), 'utf8');

function numberAfter(text: string, key: string): number | undefined {
  const m = text.match(new RegExp(`${key}\\s*:\\s*(\\d+)`));
  return m ? Number(m[1]) : undefined;
}

describe('4.44 超时治理配置契约', () => {
  it('vitest.config.ts 设置全局 testTimeout >= 120000 且并发 <= 2', () => {
    const config = read('vitest.config.ts');
    expect(numberAfter(config, 'testTimeout')).toBeGreaterThanOrEqual(120000);
    expect(numberAfter(config, 'hookTimeout')).toBeGreaterThanOrEqual(60000);
    expect(numberAfter(config, 'maxWorkers')).toBeLessThanOrEqual(2);
    expect(numberAfter(config, 'minWorkers')).toBeGreaterThanOrEqual(1);
  });

  it('setupTests.ts 放宽 Testing Library asyncUtilTimeout >= 15000', () => {
    const setup = read('src/setupTests.ts');
    expect(numberAfter(setup, 'asyncUtilTimeout')).toBeGreaterThanOrEqual(15000);
  });

  it('6 个历史重用例文件的显式 timeout 全部 >= 180000', () => {
    const files = [
      'src/components/finance/__tests__/FinanceAdjustmentList.test.tsx',
      'src/components/finance/__tests__/FinanceInvoiceList.test.tsx',
      'src/components/finance/__tests__/FinanceRuleList.test.tsx',
      'src/pages/Order/__tests__/Detail.test.tsx',
      'src/pages/Order/__tests__/Form.test.tsx',
      'src/pages/Order/__tests__/List.test.tsx',
    ];
    for (const file of files) {
      const text = read(file);
      const explicit = [...text.matchAll(/\},\s*(\d{4,6})\s*\);/g)].map((m) => Number(m[1]));
      expect(explicit.length, `${file} 无显式 timeout`).toBeGreaterThan(0);
      expect(explicit.every((v) => v >= 180000), `${file} 仍有 <180000 的显式 timeout`).toBe(true);
    }
  });
});
