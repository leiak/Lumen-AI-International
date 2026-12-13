/**
 * pages/Procurement/__tests__/harness.tsx — 采购域页面测试基建（Iteration 4.21, T3）.
 *
 * Iteration 4.22 起实现已抽到 `@/test/renderPage`（报价/订舱复用同一份夹具），
 * 这里只保留薄转发 + 采购域常量，既有 4.21 用例的 import 路径保持不变。
 */

export {
  installJsdomShims,
  makeWrapper,
  renderPage,
} from '@/test/renderPage';
export type { RenderPageOptions } from '@/test/renderPage';

/** V54 的 7 个采购权限码 —— 测试里按需给。 */
export const ALL_PURCHASE_PERMS = [
  'purchase:view',
  'purchase:supplier',
  'purchase:contract',
  'purchase:request',
  'purchase:approve',
  'purchase:order',
  'purchase:receive',
];
