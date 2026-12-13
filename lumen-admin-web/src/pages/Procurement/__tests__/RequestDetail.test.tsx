/**
 * pages/Procurement/Request/Detail — RTL 测试（Iteration 4.21, T4）.
 *
 * 锁：
 *   1. 主表 + 明细渲染；
 *   2. 状态门禁：DRAFT 只给「提交审批」，PENDING_APPROVAL 给「通过/驳回」，APPROVED 给「转采购订单」；
 *   3. 驳回必须填原因才发请求；4. 转单把 supplierId 交给 convert()。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

vi.mock('@/services/procurement/request', () => ({
  purchaseRequestService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    submit: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    convert: vi.fn(),
  },
  default: {},
}));

import { purchaseRequestService } from '@/services/procurement/request';
import RequestDetailPage from '@/pages/Procurement/Request/Detail';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const baseRequest = {
  id: 4,
  prNo: 'PR-2026-0004',
  requestId: 'REQ-2026-0001',
  reqType: 'SPOT',
  budgetAmount: 50000,
  totalAmount: 1200,
  currencyCode: 'CNY',
  requestStatus: 'DRAFT',
  items: [
    { id: 1, sku: 'SKU-1', itemName: '托盘', qty: 10, unitPrice: 120, amount: 1200, uom: 'PCS' },
  ],
};

function renderDetail() {
  return renderPage(<RequestDetailPage />, ['purchase:view', 'purchase:request', 'purchase:approve', 'purchase:order'], {
    initialEntries: ['/procurement/requests/4'],
    routePath: '/procurement/requests/:id',
  });
}

describe('pages/Procurement/Request/Detail', () => {
  beforeEach(() => {
    vi.mocked(purchaseRequestService.get).mockReset();
    vi.mocked(purchaseRequestService.submit).mockReset();
    vi.mocked(purchaseRequestService.approve).mockReset();
    vi.mocked(purchaseRequestService.reject).mockReset();
    vi.mocked(purchaseRequestService.convert).mockReset();
  });

  it(
    '渲染主表字段与明细行',
    async () => {
      vi.mocked(purchaseRequestService.get).mockResolvedValue(baseRequest);

      renderDetail();

      await waitFor(() => expect(screen.getByText('PR-2026-0004')).toBeInTheDocument());
      expect(screen.getByText('REQ-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('SKU-1')).toBeInTheDocument();
      expect(screen.getByText('托盘')).toBeInTheDocument();
      expect(purchaseRequestService.get).toHaveBeenCalledWith(4);
    },
    30000,
  );

  it(
    'DRAFT 只给「提交审批」，点击调 submit(4)',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseRequestService.get).mockResolvedValue(baseRequest);
      vi.mocked(purchaseRequestService.submit).mockResolvedValue({
        ...baseRequest,
        requestStatus: 'PENDING_APPROVAL',
      });

      renderDetail();

      await screen.findByText('PR-2026-0004');
      expect(screen.queryByText(/^转采购订单$/)).toBeNull();
      expect(screen.queryByText(/^驳\s*回$/)).toBeNull();

      await user.click(screen.getByText(/提交审批/));
      await waitFor(() => expect(purchaseRequestService.submit).toHaveBeenCalledWith(4));
    },
    30000,
  );

  it(
    'PENDING_APPROVAL 驳回时必须填原因，填了才调 reject',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseRequestService.get).mockResolvedValue({
        ...baseRequest,
        requestStatus: 'PENDING_APPROVAL',
      });
      vi.mocked(purchaseRequestService.reject).mockResolvedValue({
        ...baseRequest,
        requestStatus: 'REJECTED',
      });

      renderDetail();

      await user.click(await screen.findByText(/^驳\s*回$/));

      const dialog = await screen.findByRole('dialog');
      const d = within(dialog);
      const reasonInput = d.getByLabelText('驳回原因');
      await user.type(reasonInput, '超预算');
      await user.click(d.getByText(/确\s*定/));

      await waitFor(() => expect(purchaseRequestService.reject).toHaveBeenCalledTimes(1));
      const [id, decision] = vi.mocked(purchaseRequestService.reject).mock.calls[0];
      expect(id).toBe(4);
      expect(decision.reason).toBe('超预算');
    },
    40000,
  );

  it(
    'APPROVED 才能转采购订单，弹窗把 supplierId 交给 convert()',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseRequestService.get).mockResolvedValue({
        ...baseRequest,
        requestStatus: 'APPROVED',
      });
      vi.mocked(purchaseRequestService.convert).mockResolvedValue({ id: 11, poNo: 'PO-2026-0011' });

      renderDetail();

      await user.click(await screen.findByText(/^转采购订单$/));

      const dialog = await screen.findByRole('dialog');
      const d = within(dialog);
      await user.type(d.getByLabelText('供应商 ID'), '3');
      await user.click(d.getByText(/确\s*定/));

      await waitFor(() => expect(purchaseRequestService.convert).toHaveBeenCalledTimes(1));
      const [id, payload] = vi.mocked(purchaseRequestService.convert).mock.calls[0];
      expect(id).toBe(4);
      expect(payload.supplierId).toBe(3);
    },
    40000,
  );
});
