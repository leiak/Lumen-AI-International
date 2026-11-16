/**
 * 守卫测试 —— service 里不允许出现绝对 `/api/v1` 路径。
 *
 * 背景: `services/request.ts` 的 axios `baseURL` 是 `/api/v1`。
 * service 再写一次 `/api/v1/xxx` → axios 拼成 `/api/v1/api/v1/xxx`
 * → vite 代理只转 `/api/v1` 前缀 → 后端收到不存在的路径 → 404。
 *
 * 匹配口径: `request.<method>(` 的实参里出现以 `/api/v1` 开头的字符串字面量。
 * `/api/v1/xxx` 与 `/api/v1` 两种形态都算 —— 后者同样会拼成 `/api/v1/api/v1`。
 *
 * 已知边界 (不覆盖, 别指望这个守卫能拦住):
 * - 路径不是以字面量开头, 例如 `request.get('/api/' + 'v1/x')`
 * - 路径藏在常量里, 例如 `request.get(SOME_CONST)`
 *
 * 扫描根只有 `src/services` —— 这是**有意为之**: 其余层 (`src/pages`、
 * `src/auth` 等) 同样直接调用 `request.*`, 目前是干净的, 但不在本守卫范围。
 * 范围要不要扩到那些层, 是下一个迭代的决策, 不是这里的遗漏。
 *
 * 扫描根由本文件自身位置推导 (`import.meta.url`), 不依赖 `process.cwd()` ——
 * 从仓根跑 `vitest --root lumen-admin-web` 时后者会 ENOENT。
 * 报错里的相对路径以 `process.cwd()` 为基准, 仅用于展示。
 */
import { describe, it, expect } from 'vitest';
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * 扫描根: `src/services` (本文件在 `src/services/__tests__/` 下, 往上一级)。
 *
 * 注意别写成 `fileURLToPath(new URL('..', import.meta.url))` —— vite 的 SSR
 * 转换会把 `new URL(<字面量>, import.meta.url)` 当成「资源引用」重写,
 * `..` 会被解析成 `/src/services` 这个 http 地址, 于是 `fileURLToPath` 抛
 * "The URL must be of scheme file"。先取出本文件路径再 `join('..')` 才稳。
 */
const SERVICES_DIR = join(dirname(fileURLToPath(import.meta.url)), '..');

/**
 * 测试文件判定 —— 与 `vitest.config.ts` 的 `include` 同一套口径 (`*.test.*` /
 * `*.spec.*`)。原先按目录名 `__tests__` 跳过, 那与 vitest 的收集规则是两套定义,
 * 会漂移 —— 例如 `src/services/foo.test.ts` 不在 `__tests__/` 下, 却会被 vitest 收集。
 */
const TEST_FILE_RE = /\.(test|spec)\.[jt]sx?$/;

/**
 * 匹配 `request.<method>(` 之后出现以 `/api/v1` 开头的字符串字面量。
 * 末尾 `(?:\/|['"`])` 覆盖两种形态: `/api/v1/xxx` 与 `/api/v1` (无尾斜杠)。
 */
const ABSOLUTE_API_PREFIX_RE =
  /request\.(?:get|post|put|delete|patch)\b[^()]*?\(\s*['"`]\/api\/v1(?:\/|['"`])/;

/** 一处违规: 命中行号 + 命中行的源码文本。 */
interface Violation {
  line: number;
  text: string;
}

/** 该文件要不要扫: `.ts`/`.tsx` 源文件, 排除声明文件与测试文件。 */
function isScannableSource(name: string): boolean {
  if (!/\.(ts|tsx)$/.test(name)) return false;
  if (/\.d\.ts$/.test(name)) return false;
  return !TEST_FILE_RE.test(name);
}

/** 递归收集待扫描的源文件绝对路径。 */
function collectServiceFiles(dir: string): string[] {
  const out: string[] = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const full = join(dir, entry.name);
    if (entry.isDirectory()) {
      out.push(...collectServiceFiles(full));
    } else if (entry.isFile() && isScannableSource(entry.name)) {
      out.push(full);
    }
  }
  return out;
}

/** 每行源码的起始偏移量, 用来把匹配位置换算成行号。 */
function lineStarts(src: string): number[] {
  const starts = [0];
  for (let i = 0; i < src.length; i++) {
    if (src.charCodeAt(i) === 10) starts.push(i + 1);
  }
  return starts;
}

/** 偏移量落在第几行 (从 0 起)。 */
function lineIndexAt(starts: number[], offset: number): number {
  let lo = 0;
  let hi = starts.length - 1;
  while (lo < hi) {
    const mid = (lo + hi + 1) >> 1;
    if (starts[mid] <= offset) lo = mid;
    else hi = mid - 1;
  }
  return lo;
}

/**
 * 在一段命中文本里定位字面量 (`'` / `"` / 反引号 + `/api/v1`) 的起点。
 * 取**最后一次**出现: 命中片段以 `/api/v1` 结尾, 所以最后那次就是真正的字面量
 * (前面若有同样的文本, 只可能落在 `[^()]*?` 那段空白/泛型参数里)。
 */
function literalOffsetIn(matchText: string): number {
  let at = -1;
  const re = /['"`]\/api\/v1/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(matchText)) !== null) at = m.index;
  return at === -1 ? 0 : at;
}

/**
 * 扫一个文件, 返回它身上的全部违规 (同一行只报一次)。
 * 逐个命中位置换算行号, 这样报错能直接给出 `文件:行号: 命中行原文`。
 */
function findViolations(file: string): Violation[] {
  const src = readFileSync(file, 'utf8');
  const starts = lineStarts(src);
  const lines = src.split('\n');
  const re = new RegExp(ABSOLUTE_API_PREFIX_RE, 'g');
  const seen = new Set<number>();
  const out: Violation[] = [];
  let match: RegExpExecArray | null;
  while ((match = re.exec(src)) !== null) {
    const offset = match.index + literalOffsetIn(match[0]);
    const idx = lineIndexAt(starts, offset);
    if (seen.has(idx)) continue;
    seen.add(idx);
    out.push({ line: idx + 1, text: lines[idx].trim() });
  }
  return out;
}

describe('service 请求路径不得带绝对 /api/v1 前缀', () => {
  it('src/services 下没有任何 request 调用把 /api/v1 写死在前缀里', () => {
    const hits: Array<{ file: string; line: number; text: string }> = [];
    for (const file of collectServiceFiles(SERVICES_DIR)) {
      const rel = relative(process.cwd(), file).replace(/\\/g, '/');
      for (const v of findViolations(file)) {
        hits.push({ file: rel, line: v.line, text: v.text });
      }
    }
    // 排序: 先按文件, 再按行号 (数字序, 不是字典序 —— 否则 100 会排在 39 前面)。
    // 有了它, 失败输出才是稳定的, 跟文件系统的 readdir 顺序无关。
    hits.sort((a, b) => (a.file === b.file ? a.line - b.line : a.file < b.file ? -1 : 1));
    const offenders = hits.map((h) => `${h.file}:${h.line}: ${h.text}`);
    expect(
      offenders,
      `这些 service 用了绝对 /api/v1 路径 —— axios baseURL 已是 /api/v1, 会拼成 /api/v1/api/v1/xxx:\n${offenders.join('\n')}`
    ).toEqual([]);
  });
});
