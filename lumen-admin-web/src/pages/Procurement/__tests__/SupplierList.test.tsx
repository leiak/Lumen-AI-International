/**
 * pages/Procurement/Supplier/List — RTL 测试（Iteration 4.21, T3）.
 *
 * 锁三件事：
 *   1. 列表渲染出后端返回的供应商行（编号 + 名称 + 状态 Tag）；
 *   2. 「停用」按钮把目标 id 与 INACTIVE 传给 service（状态码不能写反）；
 *   3. 新建抽屉提交时把表单值交给 create()。
 *
 * 两个环境事实（踩过，别再踩）：
 *   - antd 会在两个汉字之间自动插空格（「保 存」「停 用」），按钮名一律用 `/保\s*存/` 这类正则；
 *   - ProTable 在窄容器下把操作列收进隐藏容器，`getByRole` 默认跳过不可见元素，
 *     所以表格内动作按钮用 `getByText` 查，不用 role。
 *
 * 只测 UI 接线，不测 HTTP —— service 已由 `services/procurement/__tests__` 锁过。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent } from '@testing-library/react';

vi.mock('@/services/procurement/supplier', () => ({
  purchaseSupplierService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    changeStatus: vi.fn(),
  },
  default: {},
}));

import { purchaseSupplierService } from '@/services/procurement/supplier';
import SupplierListPage from '@/pages/Procurement/Supplier/List';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const activeRow = {
  id: 3,
  supplierNo: 'SUP-2026-0001',
  name: '宁波远洋供应链',
  contactName: '王工',
  contactPhone: '13800000000',
  category: 'FREIGHT',
  status: 'ACTIVE',
  paymentTerms: 'NET30',
};

describe('pages/Procurement/Supplier/List', () => {
  beforeEach(() => {
    vi.mocked(purchaseSupplierService.list).mockReset();
    vi.mocked(purchaseSupplierService.create).mockReset();
    vi.mocked(purchaseSupplierService.changeStatus).mockReset();
  });

  it(
    '渲染出 supplierNo / 名称 / 状态文案',
    async () => {
      vi.mocked(purchaseSupplierService.list).mockResolvedValue([activeRow]);

      renderPage(<SupplierListPage />, ['purchase:view', 'purchase:supplier']);

      await waitFor(() => {
        expect(screen.getByText('SUP-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('宁波远洋供应链')).toBeInTheDocument();
      // 状态枚举 ACTIVE → 中文「生效中」（不能直接透出英文枚举）
      expect(screen.getByText('生效中')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '点「停用」把 (id, INACTIVE) 传给 service 并刷新列表',
    async () => {
      vi.mocked(purchaseSupplierService.list).mockResolvedValue([activeRow]);
      vi.mocked(purchaseSupplierService.changeStatus).mockResolvedValue({
        ...activeRow,
        status: 'INACTIVE',
      });

      renderPage(<SupplierListPage />, ['purchase:view', 'purchase:supplier']);

      const btn = await screen.findByText(/停\s*用/);
      fireEvent.click(btn);

      await waitFor(() => {
        expect(purchaseSupplierService.changeStatus).toHaveBeenCalledWith(3, 'INACTIVE');
      });
      // 动作后应重新拉列表（至少两次：初次 + 动作后）
      await waitFor(() => {
        expect(vi.mocked(purchaseSupplierService.list).mock.calls.length).toBeGreaterThanOrEqual(2);
      });
    },
    30000,
  );

  it(
    '新建抽屉提交时把表单值交给 create()',
    async () => {
      vi.mocked(purchaseSupplierService.list).mockResolvedValue([]);
      vi.mocked(purchaseSupplierService.create).mockResolvedValue({
        id: 9,
        supplierNo: 'SUP-2026-0009',
        name: '测试供应商',
        status: 'ACTIVE',
      });

      renderPage(<SupplierListPage />, ['purchase:view', 'purchase:supplier']);

      fireEvent.click(await screen.findByText('新建供应商'));

      const nameInput = await screen.findByLabelText('供应商名称');
      fireEvent.change(nameInput, { target: { value: '测试供应商' } });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(purchaseSupplierService.create).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(purchaseSupplierService.create).mock.calls[0][0];
      expect(payload.name).toBe('测试供应商');
    },
    30000,
  );

  it(
    '没有 purchase:supplier 权限时不渲染新建/停用入口',
    async () => {
      vi.mocked(purchaseSupplierService.list).mockResolvedValue([activeRow]);

      renderPage(<SupplierListPage />, ['purchase:view']);

      await screen.findByText('SUP-2026-0001');
      expect(screen.queryByText('新建供应商')).toBeNull();
      expect(screen.queryByText(/停\s*用/)).toBeNull();
    },
    30000,
  );
});
