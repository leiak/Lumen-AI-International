/**
 * pages/Handling/Detail — RTL 测试（Iteration 4.24, T4）.
 *
 * V52 两台状态机：TS 任务状态由 advance 推进；HD 工单由 start/complete/exception 驱动。
 * 按钮矩阵逐格验证，system 守卫的 TS exception 不出按钮（规格 §3.2）。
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
import HandlingDetailPage from '@/pages/Handling/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 3,
  taskNo: 'TS-2026-0001',
  orderId: 7,
  fromSegmentId: 11,
  toSegmentId: 12,
  transitHubId: 21,
  tsMode: 'TRUCK',
  tsStatus: 'PENDING',
  plannedAt: '2026-12-16T09:00:00',
};

const order = {
  id: 5,
  handlingNo: 'HD-2026-0001',
  transshipmentTaskId: 3,
  workType: 'LOAD',
  resourceId: 31,
  handlerId: 41,
  hdStatus: 'SCHEDULED',
};

const ALL_PERMS = ['handling:view', 'handling:create', 'handling:advance', 'handling:order'];

const ARRIVE = /^到\s*位$/;
const LOAD = /^启\s*动\s*装\s*卸$/;
const TRANSFER = /^换\s*装\s*完\s*成$/;
const DEPART = /^离\s*场$/;
const START = /^派\s*工\s*开\s*工$/;
const COMPLETE = /^作\s*业\s*完\s*成$/;
const EXCEPTION = /^上\s*报\s*异\s*常$/;

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<HandlingDetailPage />, perms, {
    initialEntries: ['/handling/tasks/3'],
    routePath: '/handling/tasks/:id',
  });
}

describe('pages/Handling/Detail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(handlingService.getTask).mockResolvedValue(base);
    vi.mocked(handlingService.strategy).mockResolvedValue({
      taskId: 3,
      strategy: 'DIRECT_LOAD',
      reason: '枢纽容量充足',
    });
    vi.mocked(handlingService.listOrders).mockResolvedValue([]);
  });

  it(
    '渲染任务头 / 直装策略 / 工单表',
    async () => {
      vi.mocked(handlingService.listOrders).mockResolvedValue([order]);

      renderDetail();

      expect(await screen.findByText('TS-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('公路')).toBeInTheDocument();
      expect(screen.getByText('直装')).toBeInTheDocument();
      expect(screen.getByText('枢纽容量充足')).toBeInTheDocument();
      expect(screen.getByText('HD-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('待派工')).toBeInTheDocument();
    },
    60000,
  );

  const matrix: Array<{ status: string; show: RegExp[]; hide: RegExp[] }> = [
    { status: 'PENDING', show: [ARRIVE], hide: [LOAD, DEPART] },
    { status: 'ARRIVED', show: [LOAD], hide: [ARRIVE, TRANSFER] },
    { status: 'LOADING', show: [TRANSFER], hide: [LOAD, DEPART] },
    { status: 'TRANSFERRED', show: [DEPART], hide: [TRANSFER, ARRIVE] },
    { status: 'EXCEPTION', show: [], hide: [ARRIVE, LOAD, TRANSFER, DEPART] },
    { status: 'DEPARTED', show: [], hide: [ARRIVE, LOAD, TRANSFER, DEPART] },
  ];

  for (const row of matrix) {
    it(
      `${row.status} 只显示合法前置态的动作`,
      async () => {
        vi.mocked(handlingService.getTask).mockResolvedValue({ ...base, tsStatus: row.status });

        renderDetail();

        await screen.findByText('TS-2026-0001');
        for (const re of row.show) expect(screen.getByText(re)).toBeInTheDocument();
        for (const re of row.hide) expect(screen.queryByText(re)).toBeNull();
      },
      60000,
    );
  }

  it(
    '点「到位」把 action=arrive 交给 advance()',
    async () => {
      vi.mocked(handlingService.advance).mockResolvedValue({ ...base, tsStatus: 'ARRIVED' });

      renderDetail();

      fireEvent.click(await screen.findByText(ARRIVE));

      await waitFor(() => {
        expect(handlingService.advance).toHaveBeenCalledWith(3, { action: 'arrive' });
      });
    },
    60000,
  );

  it(
    'SCHEDULED 工单显示「派工开工」并调用 startOrder()',
    async () => {
      vi.mocked(handlingService.listOrders).mockResolvedValue([order]);
      vi.mocked(handlingService.startOrder).mockResolvedValue({ ...order, hdStatus: 'LOADING' });

      renderDetail();

      fireEvent.click(await screen.findByText(START));

      await waitFor(() => {
        expect(handlingService.startOrder).toHaveBeenCalledWith(5);
      });
    },
    60000,
  );

  it(
    'LOADING 工单显示「作业完成」「上报异常」，无「派工开工」',
    async () => {
      vi.mocked(handlingService.listOrders).mockResolvedValue([
        { ...order, hdStatus: 'LOADING' },
      ]);

      renderDetail();

      await screen.findByText('HD-2026-0001');
      expect(screen.getByText(COMPLETE)).toBeInTheDocument();
      expect(screen.getByText(EXCEPTION)).toBeInTheDocument();
      expect(screen.queryByText(START)).toBeNull();
    },
    60000,
  );

  it(
    '上报异常把原因交给 exceptionOrder()',
    async () => {
      vi.mocked(handlingService.listOrders).mockResolvedValue([
        { ...order, hdStatus: 'LOADING' },
      ]);
      vi.mocked(handlingService.exceptionOrder).mockResolvedValue({
        ...order,
        hdStatus: 'EXCEPTION',
      });

      renderDetail();

      fireEvent.click(await screen.findByText(EXCEPTION));
      fireEvent.change(await screen.findByLabelText('异常原因'), {
        target: { value: '叉车故障' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(handlingService.exceptionOrder).toHaveBeenCalledWith(5, '叉车故障');
      });
    },
    60000,
  );

  it(
    '无 handling:order 时不派工、不显示「派工开工」',
    async () => {
      vi.mocked(handlingService.listOrders).mockResolvedValue([order]);

      renderDetail(['handling:view', 'handling:advance']);

      await screen.findByText('HD-2026-0001');
      expect(screen.queryByText(START)).toBeNull();
      expect(screen.queryByText('新建工单')).toBeNull();
    },
    60000,
  );
});
