/**
 * 4.7 Task 7 —— 货物明细行的**结构守卫** (对齐)。
 *
 * <p>这一行 9 个控件 (8 个字段 + 「删除」按钮) 的**顶部**必须齐平 —— 一排框
 * 参差不齐, 客户根本没法把这一行当成「一行货物」看。
 *
 * <p>齐平靠三件事, 全是 antd 的**静态源码契约** (不是「看着差不多」):
 *   1. `<Space align="start">` → `ant-space-align-start` →
 *      `align-items: flex-start` → 9 个 flex 子项**顶部**对齐;
 *   2. `layout="vertical"` → `.ant-form-item-vertical .ant-form-item-row
 *      { flex-direction: column }` → **label 在上、control 在下**;
 *   3. `.ant-form-item-label { white-space: nowrap; overflow: hidden }` →
 *      label 块**永远单行** (文案再长也不换行、不增高) → 9 个 label 块**等高**。
 * ⇒ label 块等高 + 顶部对齐 ⇒ 9 个控件的顶部**精确**落在同一条线上。
 *
 * <p><b>前提没了, 齐平就没了</b> —— 所以这三条都要有断言守着。尤其第 1 条:
 * `align="start"` 一旦被改回默认的 `center`, 就变成**中心**对齐 → 控件全错位,
 * 而改之前**没有任何测试锁着它**。
 *
 * <p>这份测试锁的是**结构契约** (DOM 形状 + label 与控件的绑定), 不是「数数」——
 * 「每个 Form.Item 恰好 1 个 label」正是「控件顶部对齐」的前提本身。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import FreightOrderCreate from '../Create';

vi.mock('../../../services/portalFreightOrderService');

/** 8 个字段的 label 文案, 顺序 = 它们在 `.ant-space-item` 里的序号。 */
const FIELD_LABELS = [
  '品名',
  '件数',
  '重量 (kg)',
  '体积 (m³)',
  'HS 编码',
  '危险品',
  'UN 编号',
  '危险品类别',
];

/** 按钮查找 —— 归一化掉 antd 自动插入的空格 (同 Create.test.tsx 的做法)。 */
function buttonByText(text: string): HTMLElement {
  const hit = screen
    .queryAllByRole('button')
    .find((b) => (b.textContent ?? '').replace(/\s+/g, '') === text);
  if (!hit) throw new Error(`找不到按钮: ${text}`);
  return hit;
}

/** 渲染下单页 + 加一行货物明细, 返回那一行的 `.ant-space` 元素。 */
async function renderCargoRow(): Promise<HTMLElement> {
  render(
    <MemoryRouter initialEntries={['/freight-orders/new']}>
      <FreightOrderCreate />
    </MemoryRouter>
  );
  fireEvent.click(buttonByText('添加货物明细'));
  await waitFor(() => {
    expect(screen.getByPlaceholderText('品名')).toBeTruthy();
  });
  return screen.getByPlaceholderText('品名').closest('.ant-space') as HTMLElement;
}

describe('货物明细行的对齐结构', () => {
  it('9 个子项 (8 个字段 + 删除按钮) 结构一致 —— 控件顶部才会齐平', async () => {
    const space = await renderCargoRow();

    // ① **前提**: Space 必须是 align="start" (`ant-space-align-start` →
    //    `align-items: flex-start` → 顶部对齐)。改回默认的 `center` 就是
    //    **中心**对齐 → 9 个子项的控件全错位 —— 这条之前没有任何测试锁着。
    expect(space.classList.contains('ant-space-align-start')).toBe(true);

    const items = Array.from(space.querySelectorAll(':scope > .ant-space-item'));
    // 8 个字段 + 「删除」按钮
    expect(items).toHaveLength(9);

    items.forEach((item) => {
      // ② 每个子项**恰好 1 个** Form.Item
      const formItems = item.querySelectorAll('.ant-form-item');
      expect(formItems).toHaveLength(1);
      // ③ vertical 布局 → label 在上、control 在下
      expect(formItems[0].classList.contains('ant-form-item-vertical')).toBe(true);
      // ④ **恰好 1 个** `.ant-form-item-label > label` —— 这一条直接对应
      //    「控件顶部对齐」的前提: 没有 label 的那个控件会顶到 label 行那一层,
      //    顶部偏高 → 错位 (一半有 label 一半没有就是这么来的)。
      const labels = formItems[0].querySelectorAll('.ant-form-item-label > label');
      expect(labels).toHaveLength(1);
      // ⑤ label 是**单行**的 (nowrap) —— 不换行就不会增高, 9 个 label 块才等高
      expect(labels[0].querySelectorAll('br')).toHaveLength(0);
      // ⑥ control 恰好 1 个, 且里面恰好 1 个 `.ant-form-item-control-input`
      const controls = formItems[0].querySelectorAll('.ant-form-item-control');
      expect(controls).toHaveLength(1);
      const controlKids = Array.from(controls[0].children);
      expect(controlKids).toHaveLength(1);
      expect(controlKids[0].classList.contains('ant-form-item-control-input')).toBe(true);
    });

    // ⑦ 8 个字段的 label 的 `for` 都能命中**真实控件** —— label 与控件的绑定
    //    断了 = 点 label 点不到输入框 = 可用性缺陷。
    for (let i = 0; i < FIELD_LABELS.length; i++) {
      const label = items[i].querySelector(
        '.ant-form-item-label > label'
      ) as HTMLLabelElement;
      expect(label.textContent).toBe(FIELD_LABELS[i]);
      const forId = label.getAttribute('for');
      expect(forId).toBeTruthy();
      const ctrl = document.getElementById(forId as string);
      expect(ctrl).not.toBeNull();
      // 命中的控件必须就在**同一个** Form.Item 里 (不能张冠李戴)
      expect(items[i].contains(ctrl)).toBe(true);
    }

    // ⑧ 「删除」按钮那个 Form.Item 的 label 是**占位**: 不露字 (aria-hidden +
    //    visibility: hidden) 但**保留高度** —— 那个高度正是它与输入框齐平的原因。
    const delLabel = items[8].querySelector(
      '.ant-form-item-label > label'
    ) as HTMLLabelElement;
    expect(delLabel.getAttribute('for')).toBeNull(); // 它不是表单字段
    expect(delLabel.textContent?.trim()).toBe(''); // 不露字
    expect(delLabel.innerHTML).toContain('aria-hidden="true"');
    expect(delLabel.innerHTML).toContain('visibility: hidden');
  }, 180000);
});
