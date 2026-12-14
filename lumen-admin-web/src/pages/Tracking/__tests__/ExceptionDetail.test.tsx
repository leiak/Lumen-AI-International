/**
 * pages/Tracking/ExceptionDetail — RTL 测试（Iteration 4.23, T4）.
 *
 * 按钮矩阵按 V49 的 EXCEPTION 状态机逐格验证（规格 §3.2）：
 *   PENDING   → 受理指派（exception:assign）
 *   PROCESSING→ 升级 / 转工单 / 解决
 *   RESOLVED  → 关闭（exception:close）
 *   CLOSED    → 重开（exception:reopen）
 *   TICKETED  → 终态，无动作
 *
 * 动作按钮里两字词会被 antd 插空格（「升 级」「解 决」「关 闭」「重 开」），断言一律用正则。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/tracking/exception', () => ({
  exceptionService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    assign: vi.fn(),
    escalate: vi.fn(),
    ticket: vi.fn(),
    resolve: vi.fn(),
    close: vi.fn(),
    reopen: vi.fn(),
  },
  default: {},
}));

import { exceptionService } from '@/services/tracking/exception';
import ExceptionDetailPage from '@/pages/Tracking/Exception/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 4,
  exceptionNo: 'EXC-2026-0001',
  orderId: 11,
  exceptionType: 'DELAY',
  severity: 'HIGH',
  status: 'PENDING',
  escalatedLevel: 0,
  slaFirstResponseAt: '2026-12-14T09:15:00',
  slaResolveAt: '2026-12-14T13:00:00',
  description: '上海港压港两天',
  responsibleParty: 'CARRIER',
};

const ALL_PERMS = [
  'exception:view',
  'exception:assign',
  'exception:escalate',
  'exception:resolve',
  'exception:close',
  'exception:reopen',
];

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<ExceptionDetailPage />, perms, {
    initialEntries: ['/tracking/exceptions/4'],
    routePath: '/tracking/exceptions/:id',
  });
}

describe('pages/Tracking/ExceptionDetail', () => {
  beforeEach(() => {
    for (const fn of ['get', 'assign', 'escalate', 'ticket', 'resolve', 'close', 'reopen']) {
      vi.mocked(exceptionService[fn as 'get']).mockReset();
    }
  });

  it(
    '渲染异常号 / 等级 / 状态 / 描述 / 负责方',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue(base);

      renderDetail();

      expect(await screen.findByText('EXC-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('上海港压港两天')).toBeInTheDocument();
      expect(screen.getByText('承运人')).toBeInTheDocument();
      expect(screen.getByText('待处理')).toBeInTheDocument();
    },
    60000,
  );

  it(
    'PENDING 点「受理指派」把处理人交给 assign()',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue(base);
      vi.mocked(exceptionService.assign).mockResolvedValue({ ...base, status: 'PROCESSING' });

      renderDetail();

      fireEvent.click(await screen.findByText('受理指派'));
      fireEvent.change(await screen.findByLabelText('处理人 ID'), { target: { value: '88' } });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(exceptionService.assign).toHaveBeenCalledWith(4, 88);
      });
    },
    60000,
  );

  it(
    'PROCESSING 显示升级/转工单/解决，不显示受理指派与关闭',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue({ ...base, status: 'PROCESSING' });

      renderDetail();

      await screen.findByText('EXC-2026-0001');
      // 锚定匹配：详情页有「升级层级」「解决方案」字段标签，宽松正则会撞车
      expect(screen.getByText(/^升\s*级$/)).toBeInTheDocument();
      expect(screen.getByText(/^转工单$/)).toBeInTheDocument();
      expect(screen.getByText(/^解\s*决$/)).toBeInTheDocument();
      expect(screen.queryByText('受理指派')).toBeNull();
      expect(screen.queryByText(/^关\s*闭$/)).toBeNull();
    },
    60000,
  );

  it(
    'RESOLVED 点「关闭」调用 close()',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue({ ...base, status: 'RESOLVED' });
      vi.mocked(exceptionService.close).mockResolvedValue({ ...base, status: 'CLOSED' });

      renderDetail();

      fireEvent.click(await screen.findByText(/^关\s*闭$/));

      await waitFor(() => {
        expect(exceptionService.close).toHaveBeenCalledWith(4);
      });
    },
    60000,
  );

  it(
    'CLOSED 点「重开」把原因交给 reopen()',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue({ ...base, status: 'CLOSED' });
      vi.mocked(exceptionService.reopen).mockResolvedValue({ ...base, status: 'REOPENED' });

      renderDetail();

      fireEvent.click(await screen.findByText(/^重\s*开$/));
      fireEvent.change(await screen.findByLabelText('重开原因'), {
        target: { value: '客户异议' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(exceptionService.reopen).toHaveBeenCalledWith(4, '客户异议');
      });
    },
    60000,
  );

  it(
    'TICKETED 是终态：除「返回列表」外无动作',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue({ ...base, status: 'TICKETED' });

      renderDetail();

      await screen.findByText('EXC-2026-0001');
      expect(screen.getByText('返回列表')).toBeInTheDocument();
      for (const re of [/^升\s*级$/, /^解\s*决$/, /^关\s*闭$/, /^重\s*开$/, /^转工单$/]) {
        expect(screen.queryByText(re)).toBeNull();
      }
    },
    60000,
  );

  it(
    '无 exception:close 时 RESOLVED 不显示「关闭」',
    async () => {
      vi.mocked(exceptionService.get).mockResolvedValue({ ...base, status: 'RESOLVED' });

      renderDetail(['exception:view']);

      await screen.findByText('EXC-2026-0001');
      expect(screen.queryByText(/^关\s*闭$/)).toBeNull();
    },
    60000,
  );
});
