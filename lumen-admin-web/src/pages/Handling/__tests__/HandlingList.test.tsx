/**
 * pages/Handling/List — RTL 测试（Iteration 4.24, T4）.
 *
 * 锁三件事：任务行中文化（模式/状态）、新建抽屉权限与载荷、过滤参数传递。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/handling/handling', () => ({
  handlingService: {
    listTasks: vi.fn(),
    getTask: vi.fn(),
    createTask: vi.fn(),
    advance: vi.fn(),
    strategy: vi.fn(),
    listOrders: vi.fn(),
    createOrder: vi.fn(),
    startOrder: vi.fn(),
    completeOrder: vi.fn(),
    exceptionOrder: vi.fn(),
    hubs: vi.fn(),
  },
  default: {},
}));

import { handlingService } from '@/services/handling/handling';
import HandlingListPage from '@/pages/Handling/List';
import { renderPage } from '@/test/renderPage';

const loading = {
  id: 3,
  taskNo: 'TS-2026-0001',
  orderId: 7,
  fromSegmentId: 11,
  toSegmentId: 12,
  transitHubId: 21,
  tsMode: 'TRUCK',
  tsStatus: 'LOADING',
  plannedAt: '2026-12-16T09:00:00',
  actualAt: '2026-12-16T09:20:00',
};

describe('pages/Handling/List', () => {
  beforeEach(() => vi.clearAllMocks());

  it(
    '渲染任务号 / 模式中文 / 状态中文 / 计划与实际时间',
    async () => {
      vi.mocked(handlingService.listTasks).mockResolvedValue([loading]);

      renderPage(<HandlingListPage />, ['handling:view']);

      await waitFor(() => {
        expect(screen.getByText('TS-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('公路')).toBeInTheDocument();
      expect(screen.getByText('装卸中')).toBeInTheDocument();
      expect(screen.getByText('2026-12-16T09:00:00')).toBeInTheDocument();
      expect(screen.getByText('2026-12-16T09:20:00')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '有 handling:create 时可新建，提交把载荷交给 createTask()',
    async () => {
      vi.mocked(handlingService.listTasks).mockResolvedValue([loading]);
      vi.mocked(handlingService.createTask).mockResolvedValue(loading);

      renderPage(<HandlingListPage />, ['handling:view', 'handling:create']);

      fireEvent.click(await screen.findByText('新建转运任务'));
      fireEvent.change(await screen.findByLabelText('关联委托单'), { target: { value: '7' } });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(handlingService.createTask).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(handlingService.createTask).mock.calls[0][0];
      expect(payload.orderId).toBe(7);
      expect(payload.tsMode).toBe('TRUCK');
    },
    60000,
  );

  it(
    '无 handling:create 时不渲染「新建转运任务」',
    async () => {
      vi.mocked(handlingService.listTasks).mockResolvedValue([loading]);

      renderPage(<HandlingListPage />, ['handling:view']);

      await screen.findByText('TS-2026-0001');
      expect(screen.queryByText('新建转运任务')).toBeNull();
    },
    60000,
  );

  it(
    'URL 带 ?orderId=7 时首屏 listTasks 以 orderId=7 过滤（4.38 深链预填）',
    async () => {
      vi.mocked(handlingService.listTasks).mockResolvedValue([loading]);

      renderPage(<HandlingListPage />, ['handling:view'], {
        initialEntries: ['/handling/tasks?orderId=7'],
      });

      await waitFor(() => {
        expect(handlingService.listTasks).toHaveBeenCalledWith(
          expect.objectContaining({ orderId: 7 }),
        );
      });
      expect(await screen.findByText('TS-2026-0001')).toBeInTheDocument();
    },
    60000,
  );

  it(
    'URL 的 orderId 非法时忽略、不传数值过滤',
    async () => {
      vi.mocked(handlingService.listTasks).mockResolvedValue([loading]);

      renderPage(<HandlingListPage />, ['handling:view'], {
        initialEntries: ['/handling/tasks?orderId=abc'],
      });

      await waitFor(() => {
        expect(handlingService.listTasks).toHaveBeenCalled();
      });
      const query = vi.mocked(handlingService.listTasks).mock.calls[0]?.[0];
      expect(query?.orderId).toBeUndefined();
    },
    60000,
  );
});
