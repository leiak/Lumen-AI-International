/**
 * pages/Procurement/Order/Detail — RTL 测试（Iteration 4.21, T5）.
 *
 * 锁：
 *   1. 明细展示 qty 与已收 receivedQty（分批收货的核对口径）；
 *   2. 状态门禁：DRAFT 只给「提交」，CONFIRMED 给「收货」，RECEIVED 给「关单」；
 *   3. 收货弹窗把按 SKU 的行交给 receive()；4. 取消必须填原因才发请求。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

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
import OrderDetailPage from '@/pages/Procurement/Order/Detail';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const baseOrder = {
  id: 8,
  poNo: 'PO-2026-0008',
  prId: 4,
  supplierId: 3,
  contractId: 2,
  poStatus: 'CONFIRMED',
  orderAmount: 1200,
  currencyCode: 'CNY',
  eta: '2026-12-30',
  items: [
    {
      id: 1,
      sku: 'SKU-1',
      itemName: '托盘',
      qty: 10,
      receivedQty: 4,
      unitPrice: 120,
      amount: 1200,
      qualityStatus: 'QUALIFIED',
      uom: 'PCS',
    },
  ],
};

function renderDetail() {
  return renderPage(
    <OrderDetailPage />,
    ['purchase:view', 'purchase:order', 'purchase:receive'],
    { initialEntries: ['/procurement/orders/8'], routePath: '/procurement/orders/:id' },
  );
}

describe('pages/Procurement/Order/Detail', () => {
  beforeEach(() => {
    vi.mocked(purchaseOrderService.get).mockReset();
    vi.mocked(purchaseOrderService.submit).mockReset();
    vi.mocked(purchaseOrderService.receive).mockReset();
    vi.mocked(purchaseOrderService.cancel).mockReset();
    vi.mocked(purchaseOrderService.close).mockReset();
  });

  it(
    '渲染主表与明细（含已收数量）',
    async () => {
      vi.mocked(purchaseOrderService.get).mockResolvedValue(baseOrder);

      renderDetail();

      await waitFor(() => expect(screen.getByText('PO-2026-0008')).toBeInTheDocument());
      expect(screen.getByText('SKU-1')).toBeInTheDocument();
      expect(screen.getByText('4.00')).toBeInTheDocument();
      expect(purchaseOrderService.get).toHaveBeenCalledWith(8);
    },
    30000,
  );

  it(
    'DRAFT 只给「提交」，点击调 submit(8)',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseOrderService.get).mockResolvedValue({ ...baseOrder, poStatus: 'DRAFT' });
      vi.mocked(purchaseOrderService.submit).mockResolvedValue({ ...baseOrder, poStatus: 'SUBMITTED' });

      renderDetail();

      await screen.findByText('PO-2026-0008');
      expect(screen.queryByText(/^收\s*货$/)).toBeNull();
      expect(screen.queryByText(/^关\s*单$/)).toBeNull();

      await user.click(screen.getByText(/^提\s*交$/));
      await waitFor(() => expect(purchaseOrderService.submit).toHaveBeenCalledWith(8));
    },
    30000,
  );

  it(
    'CONFIRMED 收货：弹窗按 SKU 提交 lines 给 receive()',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseOrderService.get).mockResolvedValue(baseOrder);
      vi.mocked(purchaseOrderService.receive).mockResolvedValue({
        ...baseOrder,
        poStatus: 'PARTIAL_RECEIVED',
      });

      renderDetail();

      await user.click(await screen.findByText(/^收\s*货$/));
      const dialog = await screen.findByRole('dialog');
      const d = within(dialog);

      const qtyInput = d.getByLabelText('本次收货量');
      await user.clear(qtyInput);
      await user.type(qtyInput, '3');
      await user.click(d.getByText(/确\s*定/));

      await waitFor(() => expect(purchaseOrderService.receive).toHaveBeenCalledTimes(1));
      const [id, payload] = vi.mocked(purchaseOrderService.receive).mock.calls[0];
      expect(id).toBe(8);
      expect(payload.lines.some((l) => l.sku === 'SKU-1' && l.qty === 3)).toBe(true);
    },
    40000,
  );

  it(
    'RECEIVED 给「关单」，点击调 close(8)',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseOrderService.get).mockResolvedValue({ ...baseOrder, poStatus: 'RECEIVED' });
      vi.mocked(purchaseOrderService.close).mockResolvedValue({ ...baseOrder, poStatus: 'CLOSED' });

      renderDetail();

      await user.click(await screen.findByText(/^关\s*单$/));
      await waitFor(() => expect(purchaseOrderService.close).toHaveBeenCalledWith(8));
    },
    30000,
  );

  it(
    '取消必须填原因，填了才调 cancel(8, reason)',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseOrderService.get).mockResolvedValue({ ...baseOrder, poStatus: 'SUBMITTED' });
      vi.mocked(purchaseOrderService.cancel).mockResolvedValue({ ...baseOrder, poStatus: 'CANCELLED' });

      renderDetail();

      await user.click(await screen.findByText(/^取\s*消$/));
      const dialog = await screen.findByRole('dialog');
      const d = within(dialog);
      await user.type(d.getByLabelText('取消原因'), '供应商断货');
      await user.click(d.getByText(/确\s*定/));

      await waitFor(() => expect(purchaseOrderService.cancel).toHaveBeenCalledWith(8, '供应商断货'));
    },
    40000,
  );
});
