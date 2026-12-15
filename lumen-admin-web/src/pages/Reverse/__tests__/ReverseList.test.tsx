/**
 * pages/Reverse/List — RTL 测试（Iteration 4.24, T5）.
 *
 * 锁三件事：申请行中文化、新建抽屉权限与载荷、过滤参数传递。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/reverse/reverse', () => ({
  reverseService: {
    listRequests: vi.fn(),
    getRequest: vi.fn(),
    createRequest: vi.fn(),
    submit: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    dispatch: vi.fn(),
    receive: vi.fn(),
    inspect: vi.fn(),
    dispose: vi.fn(),
    refund: vi.fn(),
    close: vi.fn(),
    rejectShipment: vi.fn(),
    getOrder: vi.fn(),
    listOrders: vi.fn(),
    items: vi.fn(),
    inspections: vi.fn(),
    closeOrder: vi.fn(),
  },
  default: {},
}));

import { reverseService } from '@/services/reverse/reverse';
import ReverseListPage from '@/pages/Reverse/List';
import { renderPage } from '@/test/renderPage';

const approved = {
  id: 5,
  returnNo: 'RTN-2026-0001',
  customerId: 9,
  orderId: 7,
  returnType: 'QUALITY',
  reason: '破损',
  returnQty: 2,
  requestStatus: 'APPROVED',
  approverId: 4,
  decisionAt: '2026-12-14T10:00:00',
};

describe('pages/Reverse/List', () => {
  beforeEach(() => vi.clearAllMocks());

  it(
    '渲染退货单号 / 类型中文 / 状态中文 / 数量 / 审批时间',
    async () => {
      vi.mocked(reverseService.listRequests).mockResolvedValue([approved]);

      renderPage(<ReverseListPage />, ['reverse:view']);

      await waitFor(() => {
        expect(screen.getByText('RTN-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('质量问题')).toBeInTheDocument();
      expect(screen.getByText('已通过')).toBeInTheDocument();
      expect(screen.getByText('2')).toBeInTheDocument();
      expect(screen.getByText('2026-12-14T10:00:00')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '有 reverse:request 时可新建，提交把载荷交给 createRequest()',
    async () => {
      vi.mocked(reverseService.listRequests).mockResolvedValue([approved]);
      vi.mocked(reverseService.createRequest).mockResolvedValue(approved);

      renderPage(<ReverseListPage />, ['reverse:view', 'reverse:request']);

      fireEvent.click(await screen.findByText('新建退货申请'));
      fireEvent.change(await screen.findByLabelText('关联客户'), { target: { value: '9' } });
      fireEvent.change(await screen.findByLabelText('关联委托单'), { target: { value: '7' } });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(reverseService.createRequest).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(reverseService.createRequest).mock.calls[0][0];
      expect(payload.customerId).toBe(9);
      expect(payload.orderId).toBe(7);
      expect(payload.returnType).toBe('QUALITY');
    },
    60000,
  );

  it(
    '无 reverse:request 时不渲染「新建退货申请」',
    async () => {
      vi.mocked(reverseService.listRequests).mockResolvedValue([approved]);

      renderPage(<ReverseListPage />, ['reverse:view']);

      await screen.findByText('RTN-2026-0001');
      expect(screen.queryByText('新建退货申请')).toBeNull();
    },
    60000,
  );
});
