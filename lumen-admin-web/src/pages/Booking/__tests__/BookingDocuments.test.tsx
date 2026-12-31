/**
 * pages/Booking/Detail — BL / SI / 集装箱页签 RTL 测试 (Iteration 4.59).
 *
 * 锁三件事：
 *   ① 页签按权限显示/隐藏（无 bl:view/si:view/container:view 时不渲染 Tabs、不发列表请求）；
 *   ② 各页签列表渲染 + 行内动作（按状态 + 权限）与新建表单提交入参；
 *   ③ 集装箱下一节点 / 异常 / 登记。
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

vi.mock('@/services/booking/document', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/booking/document')>();
  return {
    ...actual,
    blService: {
      listByBooking: vi.fn(),
      get: vi.fn(),
      create: vi.fn(),
      submit: vi.fn(),
      confirm: vi.fn(),
      returnDraft: vi.fn(),
      amend: vi.fn(),
      issue: vi.fn(),
      release: vi.fn(),
      telexRelease: vi.fn(),
      voidBl: vi.fn(),
    },
    siService: {
      listByBooking: vi.fn(),
      get: vi.fn(),
      create: vi.fn(),
      submit: vi.fn(),
      confirm: vi.fn(),
      reject: vi.fn(),
      complete: vi.fn(),
    },
    containerService: {
      listByBooking: vi.fn(),
      get: vi.fn(),
      create: vi.fn(),
      transition: vi.fn(),
    },
  };
});

import { bookingService } from '@/services/booking/booking';
import { blService, containerService, siService } from '@/services/booking/document';
import BookingDetailPage from '@/pages/Booking/Detail';
import { installJsdomShims } from '@/test/renderPage';
import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';

const base = {
  id: 6,
  bookingNo: 'BK-2026-0001',
  orderId: 11,
  carrierId: 21,
  bookingStatus: 'CONFIRMED',
  bookingChannel: 'EMAIL',
  vesselName: 'EVER GIVEN',
  voyageNo: '001E',
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2026-12-25',
  eta: '2027-01-08',
  cargo: [],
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
            </Routes>
          </MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>,
  );
}

describe('pages/Booking/Detail 4.59 BL/SI/集装箱页签', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(bookingService.get).mockResolvedValue({ ...base });
    vi.mocked(blService.listByBooking).mockResolvedValue([]);
    vi.mocked(siService.listByBooking).mockResolvedValue([]);
    vi.mocked(containerService.listByBooking).mockResolvedValue([]);
  });

  it('无单证查看权限时不渲染页签、不发列表请求', async () => {
    renderDetail(['booking:view']);

    await waitFor(() => {
      expect(screen.getByText('BK-2026-0001')).toBeInTheDocument();
    });
    expect(screen.queryByText('提单 BL')).toBeNull();
    expect(screen.queryByText('补料 SI')).toBeNull();
    expect(screen.queryByText('集装箱')).toBeNull();
    expect(blService.listByBooking).not.toHaveBeenCalled();
    expect(siService.listByBooking).not.toHaveBeenCalled();
    expect(containerService.listByBooking).not.toHaveBeenCalled();
  }, 120000);

  it('BL 页签：列表渲染 + 新建提单提交 + 行内动作（提交复核 / 驳回 / 签发）', async () => {
    vi.mocked(blService.listByBooking).mockResolvedValue([
      { id: 1, blNo: 'BL-2026-0001', blType: 'ORIGINAL', blStatus: 'DRAFT', releaseType: 'ORIGINAL', originalCopies: 3 },
      { id: 2, blNo: 'BL-2026-0002', blType: 'ORIGINAL', blStatus: 'PENDING_CONFIRM' },
      { id: 3, blNo: 'BL-2026-0003', blType: 'ORIGINAL', blStatus: 'CONFIRMED' },
    ]);
    vi.mocked(blService.create).mockResolvedValue({ id: 9, blNo: 'BL-2026-0009', blStatus: 'DRAFT' });
    vi.mocked(blService.submit).mockResolvedValue({ id: 1, blNo: 'BL-2026-0001', blStatus: 'PENDING_CONFIRM' });
    vi.mocked(blService.returnDraft).mockResolvedValue({ id: 2, blNo: 'BL-2026-0002', blStatus: 'DRAFT' });
    vi.mocked(blService.issue).mockResolvedValue({ id: 3, blNo: 'BL-2026-0003', blStatus: 'ISSUED' });

    renderDetail([
      'booking:view',
      'bl:view',
      'bl:create',
      'bl:submit',
      'bl:return',
      'bl:issue',
    ]);

    await waitFor(() => {
      expect(screen.getByText('BL-2026-0001')).toBeInTheDocument();
    });
    expect(screen.getByText('草稿')).toBeInTheDocument();
    expect(screen.getByText('待客户确认')).toBeInTheDocument();
    expect(blService.listByBooking).toHaveBeenCalledWith(6);

    // 提交复核（DRAFT + bl:submit）
    fireEvent.click(screen.getByRole('button', { name: /提交复核/ }));
    await waitFor(() => {
      expect(blService.submit).toHaveBeenCalledWith(1);
    });

    // 驳回提单（PENDING_CONFIRM + bl:return）→ 弹窗填原因
    fireEvent.click(screen.getByRole('button', { name: /驳回提单/ }));
    fireEvent.change(await screen.findByLabelText('驳回原因'), { target: { value: '货描有误' } });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(blService.returnDraft).toHaveBeenCalledWith(2, '货描有误');
    });

    // 签发提单（CONFIRMED + bl:issue）→ 弹窗填日期
    fireEvent.click(screen.getByRole('button', { name: /签发提单/ }));
    fireEvent.change(await screen.findByLabelText('签发日期（YYYY-MM-DD）'), {
      target: { value: '2026-12-31' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(blService.issue).toHaveBeenCalledWith(3, '2026-12-31');
    });

    // 新建提单 → 填唛头提交
    fireEvent.click(screen.getByRole('button', { name: /新建提单/ }));
    fireEvent.change(await screen.findByLabelText('唛头'), { target: { value: 'N/M' } });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(blService.create).toHaveBeenCalledWith(
        6,
        expect.objectContaining({ blType: 'ORIGINAL', marksAndNos: 'N/M', cargo: [] }),
      );
    });
  }, 180000);

  it('SI 页签：列表渲染 + 新建补料 + 提交补料', async () => {
    vi.mocked(siService.listByBooking).mockResolvedValue([
      {
        id: 11,
        siNo: 'SI-2026-0001',
        siStatus: 'DRAFT',
        vgmWeightKg: 20000,
        vgmMethod: 'WEIGH',
        vgmCertNo: 'VGM-1',
      },
    ]);
    vi.mocked(siService.create).mockResolvedValue({ id: 12, siNo: 'SI-2026-0002', siStatus: 'DRAFT' });
    vi.mocked(siService.submit).mockResolvedValue({ id: 11, siNo: 'SI-2026-0001', siStatus: 'SUBMITTED' });

    renderDetail(['booking:view', 'si:view', 'si:create', 'si:submit']);

    fireEvent.click(await screen.findByText('补料 SI'));
    await waitFor(() => {
      expect(siService.listByBooking).toHaveBeenCalledWith(6);
    });
    expect(await screen.findByText('SI-2026-0001')).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /提交补料/ }));
    await waitFor(() => {
      expect(siService.submit).toHaveBeenCalledWith(11);
    });

    fireEvent.click(screen.getByRole('button', { name: /新建补料/ }));
    fireEvent.change(await screen.findByLabelText('VGM 证书号'), { target: { value: 'VGM-9' } });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(siService.create).toHaveBeenCalledWith(
        6,
        expect.objectContaining({ vgmCertNo: 'VGM-9', isDangerous: false }),
      );
    });
  }, 180000);

  it('集装箱页签：列表渲染 + 下一节点 + 异常 + 登记集装箱', async () => {
    vi.mocked(blService.listByBooking).mockResolvedValue([
      { id: 2, blNo: 'BL-2026-0002', blStatus: 'CONFIRMED' },
    ]);
    vi.mocked(containerService.listByBooking).mockResolvedValue([
      {
        id: 21,
        containerNo: 'MSKU1234567',
        containerTypeCode: '40HC',
        sealNo: 'S1',
        currentStatus: 'PRE_PICKUP',
        blId: 2,
        vesselName: 'EVER GIVEN',
        voyageNo: '001E',
      },
    ]);
    vi.mocked(containerService.create).mockResolvedValue({
      id: 22,
      containerNo: 'MSKU7654321',
      currentStatus: 'PRE_PICKUP',
    });
    vi.mocked(containerService.transition).mockResolvedValue({
      id: 21,
      containerNo: 'MSKU1234567',
      currentStatus: 'PICKED',
    });

    renderDetail(['booking:view', 'bl:view', 'container:view', 'container:create', 'container:transition']);

    fireEvent.click(await screen.findByText('集装箱'));
    await waitFor(() => {
      expect(containerService.listByBooking).toHaveBeenCalledWith(6);
    });
    expect(await screen.findByText('MSKU1234567')).toBeInTheDocument();
    expect(screen.getByText('待提空柜')).toBeInTheDocument();
    // BL 页签仍挂载（antd Tabs 默认保留已访问面板）+ 集装箱「关联提单」列都会渲染该提单号
    expect(screen.getAllByText('BL-2026-0002').length).toBeGreaterThan(0);

    // 下一节点：提取空柜
    fireEvent.click(screen.getByRole('button', { name: /提取空柜/ }));
    await waitFor(() => {
      expect(containerService.transition).toHaveBeenCalledWith(21, 'pick', undefined);
    });

    // 异常：填原因
    fireEvent.click(screen.getByRole('button', { name: /^异\s*常$/ }));
    fireEvent.change(await screen.findByLabelText('异常原因'), { target: { value: '柜损' } });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(containerService.transition).toHaveBeenCalledWith(21, 'exception', '柜损');
    });

    // 登记集装箱
    fireEvent.click(screen.getByRole('button', { name: /登记集装箱/ }));
    fireEvent.change(await screen.findByLabelText('柜号'), { target: { value: 'MSKU7654321' } });
    fireEvent.click(screen.getByRole('button', { name: /^确\s*定$/ }));
    await waitFor(() => {
      expect(containerService.create).toHaveBeenCalledWith(
        6,
        expect.objectContaining({ containerNo: 'MSKU7654321' }),
      );
    });
  }, 180000);
});
