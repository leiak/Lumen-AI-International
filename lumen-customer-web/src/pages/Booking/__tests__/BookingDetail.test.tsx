/**
 * 4.60 — 客户门户订舱详情页测试（订舱只读 + 提单/补料/集装箱只读页签 + BL 确认/驳回）.
 */

import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalBookingService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalBookingService')>();
  return {
    ...actual,
    portalBookingService: {
      detail: vi.fn(),
      listBls: vi.fn(),
      listSis: vi.fn(),
      listContainers: vi.fn(),
      confirmBl: vi.fn(),
      returnBl: vi.fn(),
    },
  };
});

import { portalBookingService } from '../../../services/portalBookingService';
import BookingDetail from '../BookingDetail';

const DETAIL = {
  id: 3,
  bookingNo: 'BK-2027-0001',
  bookingStatus: 'CONFIRMED',
  bookingChannel: 'EMAIL',
  bookingConfirmNo: 'SO-888',
  vesselName: 'EVER GIVEN',
  voyageNo: '001E',
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2027-01-20',
  eta: '2027-02-05',
  contractNo: 'CT-1',
  allocatedSpace: '40HC x 2',
  cargo: [
    {
      id: 1,
      containerNo: 'MSKU1234567',
      containerTypeCode: '40HC',
      qty: 1,
      weightKg: 20000,
      volumeCbm: 60,
      cargoDesc: '服装',
      isDangerous: false,
    },
  ],
};

const BLS = [
  {
    id: 11,
    blNo: 'BL-2027-0001',
    blStatus: 'PENDING_CONFIRM',
    blType: 'ORIGINAL',
    releaseType: 'ORIGINAL',
    freightTerm: 'PREPAID',
    originalCopies: 3,
  },
];

const SIS = [
  {
    id: 21,
    siNo: 'SI-2027-0001',
    siStatus: 'SUBMITTED',
    vgmWeightKg: 20000,
    vgmMethod: 'WEIGH',
    vgmCertNo: 'VGM-CERT-1',
    isDangerous: false,
  },
];

const CONTAINERS = [
  {
    id: 31,
    containerNo: 'MSKU7654321',
    currentStatus: 'GATED_IN',
    containerTypeCode: '40HC',
    sealNo: 'S1',
    blId: 11,
    vesselName: 'EVER GIVEN',
    voyageNo: '001E',
    etd: '2027-01-20',
    eta: '2027-02-05',
  },
];

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/bookings/3']}>
      <Routes>
        <Route path="/bookings/:id" element={<BookingDetail />} />
        <Route path="/bookings" element={<div>booking list</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Booking/BookingDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalBookingService.detail).mockResolvedValue(DETAIL);
    vi.mocked(portalBookingService.listBls).mockResolvedValue(BLS);
    vi.mocked(portalBookingService.listSis).mockResolvedValue(SIS);
    vi.mocked(portalBookingService.listContainers).mockResolvedValue(CONTAINERS);
    vi.mocked(portalBookingService.confirmBl).mockResolvedValue({
      ...BLS[0],
      blStatus: 'CONFIRMED',
    });
    vi.mocked(portalBookingService.returnBl).mockResolvedValue({
      ...BLS[0],
      blStatus: 'DRAFT',
    });
  });

  it(
    '渲染订舱信息/箱货与三个单证页签',
    async () => {
      renderPage();

      expect(await screen.findByText('BK-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('SO-888')).toBeInTheDocument();
      expect(screen.getByText('MSKU1234567')).toBeInTheDocument();
      expect(screen.getByText('BL-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('待客户确认')).toBeInTheDocument();

      fireEvent.click(screen.getByRole('tab', { name: '补料 SI' }));
      expect(await screen.findByText('SI-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('VGM-CERT-1')).toBeInTheDocument();

      fireEvent.click(screen.getByRole('tab', { name: '集装箱' }));
      expect(await screen.findByText('MSKU7654321')).toBeInTheDocument();
      expect(screen.getByText('已进港')).toBeInTheDocument();
      expect(portalBookingService.listBls).toHaveBeenCalledWith(3);
      expect(portalBookingService.listSis).toHaveBeenCalledWith(3);
      expect(portalBookingService.listContainers).toHaveBeenCalledWith(3);
    },
    60000,
  );

  it(
    'PENDING_CONFIRM 提单可确认：点「确认提单」调用 confirmBl 并刷新',
    async () => {
      renderPage();
      await screen.findByText('BL-2027-0001');

      fireEvent.click(screen.getByRole('button', { name: '确认提单' }));

      await waitFor(() => expect(portalBookingService.confirmBl).toHaveBeenCalledWith(11));
      await waitFor(() => expect(portalBookingService.listBls).toHaveBeenCalledTimes(2));
    },
    60000,
  );

  it(
    'PENDING_CONFIRM 提单可驳回：必填原因后调用 returnBl',
    async () => {
      renderPage();
      await screen.findByText('BL-2027-0001');

      fireEvent.click(screen.getByRole('button', { name: '驳回提单' }));
      fireEvent.change(await screen.findByPlaceholderText('请填写驳回原因'), {
        target: { value: '收货人信息有误' },
      });
      fireEvent.click(screen.getByRole('button', { name: '确定驳回' }));

      await waitFor(() =>
        expect(portalBookingService.returnBl).toHaveBeenCalledWith(11, '收货人信息有误'),
      );
    },
    60000,
  );
});
