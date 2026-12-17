/**
 * pages/Booking/List — 导出按钮测试（Iteration 4.31, T3）.
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/booking/booking', () => ({
  bookingService: {
    list: vi.fn(),
    get: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

import { bookingService } from '@/services/booking/booking';
import BookingListPage from '@/pages/Booking/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 1,
  bookingNo: 'BK-2026-0001',
  orderId: 11,
  bookingStatus: 'BOOKED',
};

describe('pages/Booking/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(bookingService.list).mockResolvedValue([row] as never);
    vi.mocked(bookingService.export).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 booking:view 渲染导出按钮，点 PDF 调 export(pdf, query)',
    async () => {
      renderPage(<BookingListPage />, ['booking:view']);

      await waitFor(() => expect(screen.getByText('BK-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 Excel')).toBeInTheDocument();
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(bookingService.export).toHaveBeenCalledTimes(1));
      expect(bookingService.export).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    '无 booking:view 不渲染导出按钮',
    async () => {
      renderPage(<BookingListPage />, ['booking:create']);

      await waitFor(() => expect(screen.getByText('BK-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
