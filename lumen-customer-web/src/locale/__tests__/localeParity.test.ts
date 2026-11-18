/**
 * 4.7 —— locale 键集一致性的守卫。
 *
 * <p>**只比 `freightOrder` 这一个子树** —— customer-web 的 `en-US.ts` 是
 * **占位词表**: `billing` / `order` 子树根本没有, `menu` 也只有 zh 的一半
 * (那个文件目前**没有任何文件 import 它**, react-i18next 的集成留待 4.5B+)
 * → 比全量必红, 那不是缺陷, 是词表还没做。
 *
 * <p>两个文件各自 `export type Locale = typeof X` —— **TS 不会**因为一边多一个
 * 键就报错 (各自的 `typeof` 就是它自己), 所以「两边的 `freightOrder` 键集
 * 必须完全一致」这条规矩**只能靠测试守住** (少一个键, 切到英文时那个
 * 字段就是 `undefined`)。
 *
 * <p>守卫覆盖**两层**:
 * <ol>
 *   <li>`freightOrder` 的**顶层 18 个键** —— 含 4.7 新增的
 *       `edit` / `editTitle` (a80ef1a) 与 `orderNoPlaceholder` (0b1d5a4);
 *       这 3 个键 4.7 之前**没人看守**, 一边少写一个 TS 也不会报错。</li>
 *   <li>`freightOrder.cargo` 子树 —— 4.7 新增的危险品 3 个文案键在里面。</li>
 * </ol>
 */

import { describe, it, expect } from 'vitest';
import { zhCN } from '../zh-CN';
import { enUS } from '../en-US';

describe('locale 键集一致性', () => {
  it('freightOrder 顶层的键集两边完全一致', () => {
    expect(Object.keys(enUS.freightOrder).sort()).toEqual(
      Object.keys(zhCN.freightOrder).sort()
    );
  });

  it('freightOrder.cargo 的键集两边完全一致', () => {
    expect(Object.keys(enUS.freightOrder.cargo).sort()).toEqual(
      Object.keys(zhCN.freightOrder.cargo).sort()
    );
  });

  // 4.7 新增的 3 个顶层键单独钉一遍 —— 上面的「顶层全量比对」已经覆盖它们,
  // 这里再点名, 是为了让「谁加的键」在守卫里能直接看到 (删掉顶层比对那条
  // 也不会连累这 3 个键失去看守)。
  it('4.7 新增的 3 个顶层键两边都在', () => {
    for (const key of ['edit', 'editTitle', 'orderNoPlaceholder'] as const) {
      expect(enUS.freightOrder[key]).toBeDefined();
      expect(zhCN.freightOrder[key]).toBeDefined();
    }
  });
});
