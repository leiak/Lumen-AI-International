/**
 * pages/Booking/List — RTL 测试（Iteration 4.22, T5）.
 *
 * 锁两件事：
 *   1. 列表渲染 bookingNo / 状态中文 / 船名航次 / 航线（船名航次是本迭代给后端 View 补的字段）；
 *   2. 订舱由委托单驱动，列表不放开新建 —— 工具栏不该出现「新建」。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor } from '@testing-library/react';

vi.mock('@/services/booking/booking', () => ({
  bookingService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    submit: vi.fn(),
    acknowledge: vi.fn(),
    confirm: vi.fn(),
    allocate: vi.fn(),
    returned: vi.fn(),
    amend: vi.fn(),
    cancel: vi.fn(),
  },
  default: {},
}));

import { bookingService } from '@/services/booking/booking';
import BookingListPage from '@/pages/Booking/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 6,
  bookingNo: 'BK-2026-0001',
  orderId: 11,
  carrierId: 21,
  bookingStatus: 'APPLYING',
  bookingChannel: 'EMAIL',
  vesselName: 'EVER GIVEN',
  voyageNo: '001E',
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2026-12-25',
  cutOffAt: '2026-12-20T18:00:00',
};

describe('pages/Booking/List', () => {
  beforeEach(() => {
    vi.mocked(bookingService.list).mockReset();
  });

  it(
    '渲染 bookingNo / 状态中文 / 船名航次 / 航线',
    async () => {
      vi.mocked(bookingService.list).mockResolvedValue([row]);

      renderPage(<BookingListPage />, ['booking:view']);

      await waitFor(() => {
        expect(screen.getByText('BK-2026-0001')).toBeInTheDocument();
      });
      // APPLYING → 「订舱中」，不能透出英文枚举
      expect(screen.getByText('订舱中')).toBeInTheDocument();
      expect(screen.getByText('EVER GIVEN / 001E')).toBeInTheDocument();
      expect(screen.getByText('SHA → LAX')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '首次加载按无过滤条件取列表（列表页不放开新建）',
    async () => {
      vi.mocked(bookingService.list).mockResolvedValue([row]);

      renderPage(<BookingListPage />, ['booking:view']);

      await screen.findByText('BK-2026-0001');
      expect(vi.mocked(bookingService.list).mock.calls[0]).toEqual([undefined, undefined]);
      expect(screen.queryByText(/新建/)).toBeNull();
    },
    30000,
  );
});
