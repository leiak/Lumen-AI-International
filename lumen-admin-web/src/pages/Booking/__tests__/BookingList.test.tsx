/**
 * pages/Booking/List — RTL 测试（Iteration 4.22 / 4.58）.
 *
 * 锁三件事：
 *   1. 列表渲染 bookingNo / 状态中文 / 船名航次 / 航线（4.22 给后端 View 补的字段）；
 *   2. 4.58 工具栏「新建订舱」按 `booking:create` 门控：有权限点击跳 `/booking/bookings/new`，
 *      无权限不渲染；首次加载仍按无过滤条件取列表。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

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

import { bookingService } from '@/services/booking/booking';
import BookingListPage from '@/pages/Booking/List';
import { renderPage, installJsdomShims } from '@/test/renderPage';
import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';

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

function renderListWithRoutes(perms: string[]) {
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
          <MemoryRouter initialEntries={['/booking/bookings']}>
            <Routes>
              <Route path="/booking/bookings" element={<BookingListPage />} />
              <Route path="/booking/bookings/new" element={<div>新建订舱落地</div>} />
            </Routes>
          </MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>,
  );
}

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
    '首次加载按无过滤条件取列表；无 booking:create 不渲染新建按钮',
    async () => {
      vi.mocked(bookingService.list).mockResolvedValue([row]);

      renderPage(<BookingListPage />, ['booking:view']);

      await screen.findByText('BK-2026-0001');
      expect(vi.mocked(bookingService.list).mock.calls[0]).toEqual([undefined, undefined]);
      expect(screen.queryByRole('button', { name: /新建订舱/ })).toBeNull();
    },
    30000,
  );

  it(
    '有 booking:create 时渲染「新建订舱」并点击跳 /booking/bookings/new',
    async () => {
      vi.mocked(bookingService.list).mockResolvedValue([row]);

      renderListWithRoutes(['booking:view', 'booking:create']);

      await screen.findByText('BK-2026-0001');
      const createBtn = screen.getByRole('button', { name: /新建订舱/ });
      fireEvent.click(createBtn);

      expect(await screen.findByText('新建订舱落地')).toBeInTheDocument();
    },
    60000,
  );
});
