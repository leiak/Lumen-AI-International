/**
 * pages/Procurement/Order/List — RTL 测试（Iteration 4.21, T5）.
 *
 * 锁：
 *   1. 列表渲染 PO 号 / 状态中文；
 *   2. 采购订单只能由申请转单产生，列表页不给「新建」入口；
 *   3. 行内「详情」可点（跳转本身在 T6 路由用例里断言）。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent } from '@testing-library/react';

vi.mock('@/services/procurement/order', () => ({
  purchaseOrderService: {
    list: vi.fn(),
    get: vi.fn(),
    submit: vi.fn(),
    confirm: vi.fn(),
    cancel: vi.fn(),
    receive: vi.fn(),
    close: vi.fn(),
  },
  default: {},
}));

import { purchaseOrderService } from '@/services/procurement/order';
import OrderListPage from '@/pages/Procurement/Order/List';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const confirmedRow = {
  id: 8,
  poNo: 'PO-2026-0008',
  prId: 4,
  supplierId: 3,
  contractId: 2,
  poStatus: 'CONFIRMED',
  orderAmount: 1200,
  currencyCode: 'CNY',
  eta: '2026-12-30',
};

describe('pages/Procurement/Order/List', () => {
  beforeEach(() => {
    vi.mocked(purchaseOrderService.list).mockReset();
  });

  it(
    '渲染 PO 号 / 状态中文 / 金额',
    async () => {
      vi.mocked(purchaseOrderService.list).mockResolvedValue([confirmedRow]);

      renderPage(<OrderListPage />, ['purchase:view']);

      await waitFor(() => expect(screen.getByText('PO-2026-0008')).toBeInTheDocument());
      expect(screen.getByText('已确认')).toBeInTheDocument();
      expect(screen.getByText('1200.00')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '列表页不提供「新建订单」入口（订单只能由申请转单产生）',
    async () => {
      vi.mocked(purchaseOrderService.list).mockResolvedValue([confirmedRow]);

      renderPage(<OrderListPage />, ['purchase:view', 'purchase:order']);

      await screen.findByText('PO-2026-0008');
      expect(screen.queryByText(/新建订单/)).toBeNull();
    },
    30000,
  );

  it(
    '点击「详情」不抛异常（跳转由 MemoryRouter 承接）',
    async () => {
      vi.mocked(purchaseOrderService.list).mockResolvedValue([confirmedRow]);

      renderPage(<OrderListPage />, ['purchase:view'], { initialEntries: ['/procurement/orders'] });
      fireEvent.click(await screen.findByText(/详\s*情/));

      expect(screen.getByText('PO-2026-0008')).toBeInTheDocument();
    },
    30000,
  );
});
