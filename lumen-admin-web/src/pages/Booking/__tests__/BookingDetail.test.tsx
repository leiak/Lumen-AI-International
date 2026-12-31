/**
 * pages/Booking/Detail — RTL 测试（Iteration 4.22, T5）.
 *
 * 订舱 7 个动作各锁一条接线（状态 → 按钮 → service 入参）：
 *   PENDING   → 提交(submit) / 取消订舱(cancel+reason)
 *   APPLYING  → 回执(acknowledge+confirmNo)
 *   CONFIRMED → 放舱(allocate+allocatedSpace)
 *   ALLOCATED → 退舱(returned+reason)
 * 另锁详情渲染（船名航次、截关时间、箱货明细）。
 *
 * 注意：动作按钮刻意用四字（「取消订舱」），避免与 Modal 的「取 消」按钮文案撞车。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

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
import BookingDetailPage from '@/pages/Booking/Detail';
import { installJsdomShims } from '@/test/renderPage';
import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';

const base = {
  id: 6,
  bookingNo: 'BK-2026-0001',
  orderId: 11,
  carrierId: 21,
  bookingChannel: 'EMAIL',
  vesselName: 'EVER GIVEN',
  voyageNo: '001E',
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2026-12-25',
  eta: '2027-01-08',
  cutOffAt: '2026-12-20T18:00:00',
  contractNo: 'CT-1',
  cargo: [
    {
      id: 1,
      containerNo: 'MSKU1234567',
      containerTypeCode: '40HC',
      qty: 1,
      weightKg: 20000,
      cargoDesc: '服装',
      isDangerous: false,
    },
  ],
};

function renderDetail(perms: string[]) {
  installJsdomShims();
  const auth: AuthContextValue = {
    user: { userId: 1, tenantId: 1, username: 'tester', roles: [], perms },
    isAuthenticated: true,
    isLoading: false,
    login: async () => {},
    logout: () => {},
    refresh: async () => 'token',
    setUser: () => {},
  } as unknown as AuthContextValue;
  return render(
    <AuthContext.Provider value={auth}>
      <ConfigProvider locale={zhCN}>
        <App>
          <MemoryRouter initialEntries={['/booking/bookings/6']}>
            <Routes>
              <Route path="/booking/bookings/:id" element={<BookingDetailPage />} />
              <Route path="/orders/:id" element={<div>委托单详情落地</div>} />
              <Route path="/booking/bookings" element={<div>订舱列表落地</div>} />
            </Routes>
          </MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>,
  );
}

describe('pages/Booking/Detail', () => {
  beforeEach(() => {
    vi.mocked(bookingService.get).mockReset();
    vi.mocked(bookingService.submit).mockReset();
    vi.mocked(bookingService.acknowledge).mockReset();
    vi.mocked(bookingService.allocate).mockReset();
    vi.mocked(bookingService.returned).mockReset();
    vi.mocked(bookingService.cancel).mockReset();
  });

  it(
    '渲染编号 / 状态 / 船名航次 / 截关时间 / 箱货明细',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'PENDING' });

      renderDetail(['booking:view']);

      await waitFor(() => {
        expect(screen.getByText('BK-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('待提交')).toBeInTheDocument();
      expect(screen.getByText('EVER GIVEN / 001E')).toBeInTheDocument();
      expect(screen.getByText('2026-12-20T18:00:00')).toBeInTheDocument();
      expect(screen.getByText('MSKU1234567')).toBeInTheDocument();
      expect(screen.getByText('服装')).toBeInTheDocument();
    },
    30000,
  );

  it(
    'PENDING 点「提交」调 submit(id)',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'PENDING' });
      vi.mocked(bookingService.submit).mockResolvedValue({ ...base, bookingStatus: 'APPLYING' });

      renderDetail(['booking:view', 'booking:submit']);

      fireEvent.click(await screen.findByText(/^提\s*交$/));

      await waitFor(() => {
        expect(bookingService.submit).toHaveBeenCalledWith(6);
      });
    },
    60000,
  );

  it(
    'APPLYING 点「回执」把确认号交给 acknowledge()',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'APPLYING' });
      vi.mocked(bookingService.acknowledge).mockResolvedValue({
        ...base,
        bookingStatus: 'BOOKED',
        bookingConfirmNo: 'SO-123',
      });

      renderDetail(['booking:view', 'booking:acknowledge']);

      fireEvent.click(await screen.findByText(/^回\s*执$/));
      fireEvent.change(await screen.findByLabelText('承运人确认号'), {
        target: { value: 'SO-123' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(bookingService.acknowledge).toHaveBeenCalledWith(6, 'SO-123');
      });
    },
    60000,
  );

  it(
    'CONFIRMED 点「放舱」把舱位交给 allocate()',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'CONFIRMED' });
      vi.mocked(bookingService.allocate).mockResolvedValue({
        ...base,
        bookingStatus: 'ALLOCATED',
        allocatedSpace: '40HC x2',
      });

      renderDetail(['booking:view', 'booking:allocate']);

      fireEvent.click(await screen.findByText(/^放\s*舱$/));
      fireEvent.change(await screen.findByLabelText('舱位'), { target: { value: '40HC x2' } });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(bookingService.allocate).toHaveBeenCalledWith(6, '40HC x2');
      });
    },
    60000,
  );

  it(
    'ALLOCATED 点「变更」把原因交给 amend()（ALLOCATED 不可退舱，只能变更/取消）',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'ALLOCATED' });
      vi.mocked(bookingService.amend).mockResolvedValue({ ...base, bookingStatus: 'AMENDED' });

      renderDetail(['booking:view', 'booking:amend', 'booking:return']);

      // 状态机口径：退舱只从 APPLYING/BOOKED/CONFIRMED 走，放舱后不给退舱入口
      expect(screen.queryByText(/退\s*舱/)).toBeNull();

      fireEvent.click(await screen.findByText(/变\s*更/));
      fireEvent.change(await screen.findByLabelText('变更原因'), {
        target: { value: '改船期' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(bookingService.amend).toHaveBeenCalledWith(6, '改船期');
      });
    },
    60000,
  );

  it(
    'CONFIRMED 点「退舱」把原因交给 returned()',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'CONFIRMED' });
      vi.mocked(bookingService.returned).mockResolvedValue({ ...base, bookingStatus: 'RETURNED' });

      renderDetail(['booking:view', 'booking:return']);

      fireEvent.click(await screen.findByText(/退\s*舱/));
      fireEvent.change(await screen.findByLabelText('退舱原因'), {
        target: { value: '客户取消出货' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(bookingService.returned).toHaveBeenCalledWith(6, '客户取消出货');
      });
    },
    60000,
  );

  it(
    'PENDING 点「取消订舱」把原因交给 cancel()',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({ ...base, bookingStatus: 'PENDING' });
      vi.mocked(bookingService.cancel).mockResolvedValue({ ...base, bookingStatus: 'CANCELLED' });

      renderDetail(['booking:view', 'booking:cancel']);

      fireEvent.click(await screen.findByText('取消订舱'));
      fireEvent.change(await screen.findByLabelText('取消原因'), { target: { value: '重复订舱' } });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(bookingService.cancel).toHaveBeenCalledWith(6, '重复订舱');
      });
    },
    60000,
  );

  it(
    '4.58 展示 VGM/SI/报关/危申报截关与网关字段，并可跳转委托单详情',
    async () => {
      vi.mocked(bookingService.get).mockResolvedValue({
        ...base,
        bookingStatus: 'PENDING',
        vgmCutOffAt: '2026-12-19T12:00:00',
        siCutOffAt: '2026-12-18T17:00:00',
        customsCutOffAt: '2026-12-17T09:30:00',
        dgrCutOffAt: '2026-12-15T16:00:00',
        gatewayAttempts: 2,
        lastGatewayError: 'GATEWAY_500',
      });

      renderDetail(['booking:view', 'order:view']);

      await screen.findByText('BK-2026-0001');
      expect(screen.getByText('VGM 截关')).toBeInTheDocument();
      expect(screen.getByText('2026-12-19T12:00:00')).toBeInTheDocument();
      expect(screen.getByText('SI 截关')).toBeInTheDocument();
      expect(screen.getByText('2026-12-18T17:00:00')).toBeInTheDocument();
      expect(screen.getByText('报关截关')).toBeInTheDocument();
      expect(screen.getByText('2026-12-17T09:30:00')).toBeInTheDocument();
      expect(screen.getByText('危申报截关')).toBeInTheDocument();
      expect(screen.getByText('2026-12-15T16:00:00')).toBeInTheDocument();
      expect(screen.getByText('网关尝试次数')).toBeInTheDocument();
      expect(screen.getByText('2')).toBeInTheDocument();
      expect(screen.getByText('最近网关错误')).toBeInTheDocument();
      expect(screen.getByText('GATEWAY_500')).toBeInTheDocument();

      const orderBtn = screen.getByRole('button', { name: /查看委托单/ });
      fireEvent.click(orderBtn);
      expect(await screen.findByText('委托单详情落地')).toBeInTheDocument();
    },
    90000,
  );
});
