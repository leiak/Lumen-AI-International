/**
 * pages/Booking/Form — RTL 测试（Iteration 4.58）.
 *
 * 锁三件事：
 *   1. URL 带 `?orderId=11` 时自动 `orderService.get(11)` 带入 ETD/ETA 与箱货首行，
 *      填齐后提交 `bookingService.create` 收到完整 payload（截关字段未填不发，日期格式固定），
 *      成功后跳到详情 `/booking/bookings/6`；
 *   2. 未选委托单且无箱货行时校验拦截，不发请求；
 *   3. 危险品行缺 UN 号 / DGR 号时校验拦截，不发请求。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import BookingFormPage from '@/pages/Booking/Form';
import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';
import { installJsdomShims } from '@/test/renderPage';

vi.mock('@/services/booking/booking', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/booking/booking')>();
  return {
    ...actual,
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
      export: vi.fn(),
    },
  };
});

vi.mock('@/services/order/orderService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/order/orderService')>();
  return {
    ...actual,
    orderService: {
      page: vi.fn(),
      get: vi.fn(),
      create: vi.fn(),
      update: vi.fn(),
      submit: vi.fn(),
      confirm: vi.fn(),
      returnToDraft: vi.fn(),
      cancel: vi.fn(),
      voidOrder: vi.fn(),
      startOperation: vi.fn(),
      deliver: vi.fn(),
      settle: vi.fn(),
      close: vi.fn(),
      export: vi.fn(),
    },
  };
});

import { bookingService } from '@/services/booking/booking';
import { orderService } from '@/services/order/orderService';
import type { OrderDetail, OrderRow } from '@/services/order/orderService';

const orderRow = (over: Partial<OrderRow> = {}): OrderRow => ({
  id: 11,
  orderNo: 'ORD-20261231-0001',
  customerId: 42,
  orderStatus: 'CONFIRMED',
  ...over,
});

function orderDetail(over: Partial<OrderDetail> = {}): OrderDetail {
  return {
    id: 11,
    orderNo: 'ORD-20261231-0001',
    customerId: 42,
    orderStatus: 'CONFIRMED',
    etd: '2026-11-20',
    eta: '2026-12-05',
    containerQty: 1,
    containerTypeCode: '40HC',
    totalWeightKg: 250,
    totalVolumeCbm: 1.5,
    marksAndNos: 'N/M',
    cargoDescription: '陶瓷杯',
    isDangerous: 0,
    cargo: [],
    serviceItems: [],
    allowedNextStates: [],
    ...over,
  } as OrderDetail;
}

function renderForm(perms: string[], entry: string) {
  installJsdomShims();
  const auth: AuthContextValue = {
    user: {
      userId: 1,
      tenantId: 1,
      username: 'tester',
      roles: [],
      perms,
    },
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
          <MemoryRouter initialEntries={[entry]}>
            <Routes>
              <Route path="/booking/bookings/new" element={<BookingFormPage />} />
              <Route path="/booking/bookings/:id" element={<div>订舱详情落地</div>} />
              <Route path="/booking/bookings" element={<div>订舱列表落地</div>} />
            </Routes>
          </MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>,
  );
}

const PERMS = ['booking:create', 'order:view'];

describe('pages/Booking/Form', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(orderService.page).mockResolvedValue({
      records: [orderRow()],
      total: 1,
      pageNum: 1,
      pageSize: 50,
    });
  });

  it(
    'URL 带 orderId 自动带入并提交完整建单 payload，成功后跳详情',
    async () => {
      vi.mocked(orderService.get).mockResolvedValue(orderDetail());
      vi.mocked(bookingService.create).mockResolvedValue({
        id: 6,
        bookingNo: 'BK-20261231-0001',
        bookingStatus: 'PENDING',
      } as never);

      renderForm(PERMS, '/booking/bookings/new?orderId=11');

      // 带入的箱货描述落到输入框
      await waitFor(
        () => {
          expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
        },
        { timeout: 15000 },
      );
      expect(vi.mocked(orderService.get)).toHaveBeenCalledWith(11);

      fireEvent.change(screen.getByLabelText('船名'), { target: { value: 'EVER GIVEN' } });
      fireEvent.change(screen.getByLabelText('承运人 ID'), { target: { value: '21' } });
      fireEvent.click(screen.getByRole('button', { name: /创建订舱/ }));

      await waitFor(
        () => {
          expect(bookingService.create).toHaveBeenCalledTimes(1);
        },
        { timeout: 15000 },
      );

      const payload = vi.mocked(bookingService.create).mock.calls[0][0];
      expect(payload).toMatchObject({
        orderId: 11,
        carrierId: 21,
        vesselName: 'EVER GIVEN',
        etd: '2026-11-20',
        eta: '2026-12-05',
        bookingChannel: 'EMAIL',
      });
      expect(payload.cutOffAt).toBeUndefined();
      expect(payload.cargo).toHaveLength(1);
      expect(payload.cargo?.[0]).toMatchObject({
        containerTypeCode: '40HC',
        qty: 1,
        weightKg: 250,
        volumeCbm: 1.5,
        marks: 'N/M',
        cargoDesc: '陶瓷杯',
        isDangerous: false,
      });

      expect(await screen.findByText('订舱详情落地')).toBeInTheDocument();
    },
    180000,
  );

  it(
    '未选委托单且无箱货行时校验拦截，不发请求',
    async () => {
      renderForm(PERMS, '/booking/bookings/new');

      const submit = await screen.findByRole('button', { name: /创建订舱/ });
      fireEvent.click(submit);

      expect(await screen.findByText('请选择委托单')).toBeInTheDocument();
      expect(await screen.findByText('请至少添加一行箱货明细')).toBeInTheDocument();
      expect(bookingService.create).not.toHaveBeenCalled();
    },
    180000,
  );

  it(
    '危险品行缺 UN 号 / DGR 号时校验拦截，不发请求',
    async () => {
      vi.mocked(orderService.get).mockResolvedValue(
        orderDetail({ isDangerous: 1, cargo: [] }),
      );

      renderForm(PERMS, '/booking/bookings/new?orderId=11');

      await waitFor(
        () => {
          expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
        },
        { timeout: 15000 },
      );
      fireEvent.click(screen.getByRole('button', { name: /创建订舱/ }));

      expect(await screen.findByText('危险品须填写 UN 号')).toBeInTheDocument();
      expect(await screen.findByText('危险品须填写 DGR 号')).toBeInTheDocument();
      expect(bookingService.create).not.toHaveBeenCalled();
    },
    180000,
  );
});
