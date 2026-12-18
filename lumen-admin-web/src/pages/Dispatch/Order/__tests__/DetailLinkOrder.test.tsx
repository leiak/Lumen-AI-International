/**
 * pages/Dispatch/Order/Detail — 4.39 城配单显式关联委托单与段/任务深链测试.
 *
 * 锁四件事:
 *   1. 未关联时不显示「查看委托单/运输段/转运任务」；有 dispatch:order:update 显示「关联委托单」。
 *   2. 已关联时按 order:view / segment:view / handling:view 显示三入口，点击分别导航。
 *   3. 缺权限不渲染对应入口（不臆造链接）。
 *   4. 「关联委托单」弹框提交调用 linkFreightOrder(id, 555)；「解除关联」调 linkFreightOrder(id, null)。
 */

import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

const navigateMock = vi.fn();
vi.mock('react-router-dom', async (importOriginal) => {
  const actual = await importOriginal<typeof import('react-router-dom')>();
  return { ...actual, useNavigate: () => navigateMock };
});

vi.mock('@/services/dispatch/deliveryOrder', () => ({
  deliveryOrderService: {
    get: vi.fn(),
    listStops: vi.fn(),
    linkFreightOrder: vi.fn(),
    getOrderRef: vi.fn(),
    assign: vi.fn(),
    load: vi.fn(),
    depart: vi.fn(),
    arrive: vi.fn(),
    sign: vi.fn(),
    cancel: vi.fn(),
    raiseException: vi.fn(),
    autoAssign: vi.fn(),
    create: vi.fn(),
  },
}));

import { deliveryOrderService } from '@/services/dispatch/deliveryOrder';
import DeliveryOrderDetail from '@/pages/Dispatch/Order/Detail';
import { renderPage } from '@/test/renderPage';

const baseOrder = {
  id: 42,
  no: 'DO-0042',
  sourceNo: 'OB-2026-0001',
  sourceType: 'OUTBOUND',
  status: 'PENDING_DISPATCH',
  warehouseId: 1,
  totalWeightKg: 10,
  totalVolumeM3: 1,
  stopCount: 0,
  createdAt: '2026-12-18T09:00:00',
  updatedAt: null,
};

function renderDetail(perms: string[]) {
  return renderPage(<DeliveryOrderDetail />, perms, {
    initialEntries: ['/dispatch/orders/42'],
    routePath: '/dispatch/orders/:id',
  });
}

describe('pages/Dispatch/Order/Detail 4.39 关联委托单', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(deliveryOrderService.listStops).mockResolvedValue([]);
  });

  it(
    '未关联时不显示深链入口；有 dispatch:order:update 显示「关联委托单」',
    async () => {
      vi.mocked(deliveryOrderService.get).mockResolvedValue({ ...baseOrder, freightOrderId: null } as never);

      renderDetail(['dispatch:order:list', 'dispatch:order:update', 'order:view', 'segment:view', 'handling:view']);

      await screen.findByText('DO-0042');
      expect(screen.getByRole('button', { name: /关联委托单/ })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /查看委托单/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /查看运输段/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /查看转运任务/ })).toBeNull();
    },
    60000,
  );

  it(
    '已关联时按权限显示三入口，点击导航到委托单/运输段/任务',
    async () => {
      vi.mocked(deliveryOrderService.get).mockResolvedValue({ ...baseOrder, freightOrderId: 900 } as never);

      renderDetail(['dispatch:order:list', 'order:view', 'segment:view', 'handling:view']);

      await screen.findByText('DO-0042');
      const orderBtn = screen.getByRole('button', { name: /查看委托单/ });
      const segBtn = screen.getByRole('button', { name: /查看运输段/ });
      const taskBtn = screen.getByRole('button', { name: /查看转运任务/ });
      // 没有 dispatch:order:update → 不显示解除/关联
      expect(screen.queryByRole('button', { name: /解除关联/ })).toBeNull();

      fireEvent.click(orderBtn);
      expect(navigateMock).toHaveBeenCalledWith('/orders/900');
      fireEvent.click(segBtn);
      expect(navigateMock).toHaveBeenCalledWith('/segment/segments?orderId=900');
      fireEvent.click(taskBtn);
      expect(navigateMock).toHaveBeenCalledWith('/handling/tasks?orderId=900');
    },
    60000,
  );

  it(
    '缺 view 权限时不渲染对应深链入口',
    async () => {
      vi.mocked(deliveryOrderService.get).mockResolvedValue({ ...baseOrder, freightOrderId: 900 } as never);

      renderDetail(['dispatch:order:list']);

      await screen.findByText('DO-0042');
      expect(screen.queryByRole('button', { name: /查看委托单/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /查看运输段/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /查看转运任务/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /关联委托单/ })).toBeNull();
      expect(screen.queryByRole('button', { name: /解除关联/ })).toBeNull();
    },
    60000,
  );

  it(
    '「关联委托单」弹框输入 ID 后调用 linkFreightOrder(42, 555) 并刷新',
    async () => {
      vi.mocked(deliveryOrderService.get).mockResolvedValue({ ...baseOrder, freightOrderId: null } as never);
      vi.mocked(deliveryOrderService.linkFreightOrder).mockResolvedValue({
        ...baseOrder,
        freightOrderId: 555,
      } as never);

      renderDetail(['dispatch:order:list', 'dispatch:order:update']);

      await screen.findByText('DO-0042');
      fireEvent.click(screen.getByRole('button', { name: /关联委托单/ }));
      const input = await screen.findByPlaceholderText('请输入委托单 ID');
      fireEvent.change(input, { target: { value: '555' } });
      fireEvent.click(screen.getByRole('button', { name: /确\s*定/ }));

      await waitFor(() => {
        expect(deliveryOrderService.linkFreightOrder).toHaveBeenCalledWith(42, 555);
      });
    },
    60000,
  );

  it(
    '「解除关联」确认后调用 linkFreightOrder(42, null)',
    async () => {
      vi.mocked(deliveryOrderService.get).mockResolvedValue({ ...baseOrder, freightOrderId: 900 } as never);
      vi.mocked(deliveryOrderService.linkFreightOrder).mockResolvedValue({
        ...baseOrder,
        freightOrderId: null,
      } as never);

      renderDetail(['dispatch:order:list', 'dispatch:order:update']);

      await screen.findByText('DO-0042');
      fireEvent.click(screen.getByRole('button', { name: /解除关联/ }));
      const dialog = await screen.findByRole('dialog');
      fireEvent.click(within(dialog).getByRole('button', { name: /解\s*除/ }));

      await waitFor(() => {
        expect(deliveryOrderService.linkFreightOrder).toHaveBeenCalledWith(42, null);
      });
    },
    60000,
  );
});
