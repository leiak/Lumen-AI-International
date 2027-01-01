/**
 * 4.60 — 客户门户「我的订舱」列表页测试（只读）.
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalBookingService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalBookingService')>();
  return {
    ...actual,
    portalBookingService: { list: vi.fn() },
  };
});

import { portalBookingService } from '../../../services/portalBookingService';
import BookingList from '../BookingList';

const BOOKINGS = [
  {
    id: 3,
    bookingNo: 'BK-2027-0001',
    bookingStatus: 'CONFIRMED',
    bookingChannel: 'EMAIL',
    vesselName: 'EVER GIVEN',
    voyageNo: '001E',
    originPort: 'SHA',
    destPort: 'LAX',
    etd: '2027-01-20',
    eta: '2027-02-05',
  },
];

function renderPage(path = '/bookings') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/bookings" element={<BookingList />} />
        <Route path="/bookings/:id" element={<div>booking detail</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Booking/BookingList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalBookingService.list).mockResolvedValue(BOOKINGS);
  });

  it(
    '渲染我的订舱列表并中文化状态/渠道',
    async () => {
      renderPage();

      expect(await screen.findByText('BK-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('已确认')).toBeInTheDocument();
      expect(screen.getByText('邮件')).toBeInTheDocument();
      expect(screen.getByText('EVER GIVEN / 001E')).toBeInTheDocument();
      expect(screen.getByText('SHA')).toBeInTheDocument();
      expect(portalBookingService.list).toHaveBeenCalledTimes(1);
    },
    60000,
  );

  it(
    '点「详情」跳 /bookings/:id',
    async () => {
      renderPage();

      await screen.findByText('BK-2027-0001');
      fireEvent.click(screen.getByRole('button', { name: '详情' }));
      expect(await screen.findByText('booking detail')).toBeInTheDocument();
    },
    60000,
  );
});
