/**
 * pages/Reverse/List + Detail — 导出按钮测试（Iteration 4.33, T2）.
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/reverse/reverse', () => ({
  reverseService: {
    listRequests: vi.fn(),
    createRequest: vi.fn(),
    exportRequests: vi.fn(),
    exportOrders: vi.fn(),
    getRequest: vi.fn(),
    listOrders: vi.fn(),
    items: vi.fn(),
    inspections: vi.fn(),
  },
  default: {},
}));

import { reverseService } from '@/services/reverse/reverse';
import ReverseListPage from '@/pages/Reverse/List';
import ReverseDetailPage from '@/pages/Reverse/Detail';
import { renderPage } from '@/test/renderPage';

const requestRow = {
  id: 5,
  returnNo: 'RTN-2026-0001',
  customerId: 9,
  orderId: 7,
  returnType: 'QUALITY',
  reason: '破损',
  returnQty: 2,
  requestStatus: 'APPROVED',
};

const orderRow = {
  id: 8,
  returnOrderNo: 'RTO-2026-0001',
  requestRef: 5,
  originType: 'RETURN',
  returnOrderStatus: 'PENDING_RECEIVE',
  returnFreight: 30,
  refundAmount: 0,
};

describe('pages/Reverse 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(reverseService.listRequests).mockResolvedValue([requestRow] as never);
    vi.mocked(reverseService.exportRequests).mockResolvedValue(new Blob(['xlsx']));
    vi.mocked(reverseService.exportOrders).mockResolvedValue(new Blob(['xlsx']));
    vi.mocked(reverseService.getRequest).mockResolvedValue(requestRow as never);
    vi.mocked(reverseService.listOrders).mockResolvedValue([orderRow] as never);
    vi.mocked(reverseService.items).mockResolvedValue([]);
    vi.mocked(reverseService.inspections).mockResolvedValue([]);
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    'List: 有 reverse:view 渲染导出按钮，点 PDF 调 exportRequests(pdf, query)',
    async () => {
      renderPage(<ReverseListPage />, ['reverse:view']);

      await waitFor(() => expect(screen.getByText('RTN-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(reverseService.exportRequests).toHaveBeenCalledTimes(1));
      expect(reverseService.exportRequests).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    'List: 无 reverse:view 不渲染导出按钮',
    async () => {
      renderPage(<ReverseListPage />, ['reverse:request']);

      await waitFor(() => expect(screen.getByText('RTN-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );

  it(
    'Detail: 逆向单表格可按当前 requestId 导出',
    async () => {
      renderPage(<ReverseDetailPage />, ['reverse:view'], {
        initialEntries: ['/reverse/requests/5'],
        routePath: '/reverse/requests/:id',
      });

      await waitFor(() => expect(screen.getByText('RTO-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 Excel'));

      await waitFor(() => expect(reverseService.exportOrders).toHaveBeenCalledTimes(1));
      expect(reverseService.exportOrders).toHaveBeenCalledWith('xlsx', { requestId: 5 });
    },
    60000,
  );
});
