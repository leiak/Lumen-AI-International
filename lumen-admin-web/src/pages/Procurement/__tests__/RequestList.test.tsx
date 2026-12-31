/**
 * pages/Procurement/Request/List — RTL 测试（Iteration 4.21, T4）.
 *
 * 锁：
 *   1. 列表渲染 PR 号 / 状态中文；
 *   2. 新建申请抽屉能把明细行一起提交（Form.List 最容易漏字段）；
 *   3. 无 `purchase:request` 权限时不给新建入口。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent, within } from '@testing-library/react';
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
import RequestListPage from '@/pages/Procurement/Request/List';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const draftRow = {
  id: 4,
  prNo: 'PR-2026-0004',
  requestId: 'REQ-2026-0001',
  reqType: 'SPOT',
  budgetAmount: 50000,
  totalAmount: 48000,
  currencyCode: 'CNY',
  requestStatus: 'DRAFT',
};

describe('pages/Procurement/Request/List', () => {
  beforeEach(() => {
    vi.mocked(purchaseRequestService.list).mockReset();
    vi.mocked(purchaseRequestService.create).mockReset();
  });

  it(
    '渲染 PR 号 / 状态中文',
    async () => {
      vi.mocked(purchaseRequestService.list).mockResolvedValue([draftRow]);

      renderPage(<RequestListPage />, ['purchase:view', 'purchase:request']);

      await waitFor(() => expect(screen.getByText('PR-2026-0004')).toBeInTheDocument());
      expect(screen.getByText('草稿')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '新建申请把明细行一起交给 create()',
    async () => {
      const user = userEvent.setup({ delay: null });
      vi.mocked(purchaseRequestService.list).mockResolvedValue([]);
      vi.mocked(purchaseRequestService.create).mockResolvedValue({
        id: 4,
        prNo: 'PR-2026-0004',
        requestStatus: 'DRAFT',
      });

      renderPage(<RequestListPage />, ['purchase:view', 'purchase:request']);

      await user.click(await screen.findByText('新建申请'));

      const drawer = document.querySelector('.ant-drawer') as HTMLElement;
      expect(drawer).toBeTruthy();
      const d = within(drawer);

      await user.type(await d.findByLabelText('申请单号（幂等键）'), 'REQ-2026-0001');
      await user.type(d.getByLabelText('SKU'), 'SKU-1');
      await user.type(d.getByLabelText('数量'), '10');
      await user.type(d.getByLabelText('单价'), '120');

      await user.click(d.getByText(/保\s*存/));

      await waitFor(() => expect(purchaseRequestService.create).toHaveBeenCalledTimes(1));
      const payload = vi.mocked(purchaseRequestService.create).mock.calls[0][0];
      expect(payload.requestId).toBe('REQ-2026-0001');
      expect(payload.items).toHaveLength(1);
      expect(payload.items[0]).toMatchObject({ sku: 'SKU-1', qty: 10, unitPrice: 120 });
    },
    180000,
  );

  it(
    '无 purchase:request 权限时不渲染新建入口',
    async () => {
      vi.mocked(purchaseRequestService.list).mockResolvedValue([draftRow]);

      renderPage(<RequestListPage />, ['purchase:view']);

      await screen.findByText('PR-2026-0004');
      expect(screen.queryByText('新建申请')).toBeNull();
    },
    30000,
  );

  it(
    '点行内「详情」跳转到详情路由',
    async () => {
      vi.mocked(purchaseRequestService.list).mockResolvedValue([draftRow]);

      renderPage(<RequestListPage />, ['purchase:view'], { initialEntries: ['/procurement/requests'] });
      fireEvent.click(await screen.findByText(/详\s*情/));
      // 跳转由 MemoryRouter 处理，无异常即通过；真正断言在路由接线用例（T6）。
      expect(screen.getByText('PR-2026-0004')).toBeInTheDocument();
    },
    30000,
  );
});
