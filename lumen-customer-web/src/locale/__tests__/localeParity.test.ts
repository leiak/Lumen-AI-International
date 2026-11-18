/**
 * 4.7 —— locale 键集一致性的守卫。
 *
 * <p>**只比 `freightOrder.cargo` 这一个子树** —— customer-web 的 `en-US.ts` 是
 * **占位词表**: `billing` / `order` 子树根本没有, `menu` 也只有 zh 的一半
 * (那个文件目前**没有任何文件 import 它**, react-i18next 的集成留待 4.5B+)
 * → 比全量必红, 那不是缺陷, 是词表还没做。
 *
 * <p>两个文件各自 `export type Locale = typeof X` —— **TS 不会**因为一边多一个
 * 键就报错 (各自的 `typeof` 就是它自己), 所以「两边的 `freightOrder.cargo`
 * 键集必须完全一致」这条规矩**只能靠测试守住** (少一个键, 切到英文时那个
 * 字段就是 `undefined`)。
 */

import { describe, it, expect } from 'vitest';
import { zhCN } from '../zh-CN';
import { enUS } from '../en-US';

describe('locale 键集一致性', () => {
  it('freightOrder.cargo 的键集两边完全一致', () => {
    expect(Object.keys(enUS.freightOrder.cargo).sort()).toEqual(
      Object.keys(zhCN.freightOrder.cargo).sort()
    );
  });
});
