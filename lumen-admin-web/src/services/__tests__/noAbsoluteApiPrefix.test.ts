/**
 * 守卫测试 —— service 里不允许出现绝对 `/api/v1/` 路径。
 *
 * 背景：`services/request.ts` 的 axios `baseURL` 是 `/api/v1`。
 * service 再写一次 `/api/v1/xxx` → axios 拼成 `/api/v1/api/v1/xxx`
 * → vite 代理只转 `/api/v1` 前缀 → 后端收到不存在的路径 → 404。
 *
 * 本测试扫 `src/services` 下所有非测试源文件（跳过 `__tests__/`），
 * 命中即失败 —— 4.7 修掉的这个缺陷不能再长回来。
 *
 * 路径基准用 `process.cwd()`：vitest 的 root 就是 `lumen-admin-web` 包根。
 */
import { describe, it, expect } from 'vitest';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

const SERVICES_DIR = join(process.cwd(), 'src', 'services');

/** 匹配「request.<method>(...) 的第一个参数是以 /api/v1/ 开头的字符串」。 */
const ABSOLUTE_API_PREFIX =
  /request\.(?:get|post|put|delete|patch)\b[^()]*?\(\s*['"`]\/api\/v1\//;

function collectServiceFiles(dir: string): string[] {
  const out: string[] = [];
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) {
      if (entry === '__tests__') continue; // 测试文件里的断言是「期望值」，不是真实请求
      out.push(...collectServiceFiles(full));
    } else if (/\.(ts|tsx)$/.test(entry) && !/\.d\.ts$/.test(entry)) {
      out.push(full);
    }
  }
  return out;
}

describe('service 请求路径不得带绝对 /api/v1 前缀', () => {
  it('src/services 下没有任何 request 调用把 /api/v1 写死在前缀里', () => {
    const offenders: string[] = [];
    for (const file of collectServiceFiles(SERVICES_DIR)) {
      const src = readFileSync(file, 'utf8');
      if (ABSOLUTE_API_PREFIX.test(src)) {
        offenders.push(relative(process.cwd(), file));
      }
    }
    expect(
      offenders,
      `这些 service 用了绝对 /api/v1 路径 —— axios baseURL 已是 /api/v1, 会拼成 /api/v1/api/v1/xxx:\n${offenders.join('\n')}`
    ).toEqual([]);
  });
});
