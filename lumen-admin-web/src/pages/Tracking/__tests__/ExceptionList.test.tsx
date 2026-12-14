/**
 * pages/Tracking/ExceptionList — RTL 测试（Iteration 4.23, T4）.
 *
 * 锁三件事：
 *   1. 异常行渲染 exceptionNo / 类型 / 等级中文 / 状态中文 / 升级层级；
 *   2. 有 `exception:assign` 时出现「新建异常」抽屉，提交把 body 交给 create；
 *   3. 无权限时「新建异常」不渲染（门禁对齐后端 `@PreAuthorize('exception:assign')`）。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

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
import ExceptionListPage from '@/pages/Tracking/Exception/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 4,
  exceptionNo: 'EXC-2026-0001',
  orderId: 11,
  exceptionType: 'DELAY',
  severity: 'HIGH',
  status: 'PROCESSING',
  escalatedLevel: 1,
  slaResolveAt: '2026-12-14T13:00:00',
};

describe('pages/Tracking/ExceptionList', () => {
  beforeEach(() => {
    vi.mocked(exceptionService.list).mockReset();
    vi.mocked(exceptionService.create).mockReset();
  });

  it(
    '渲染 exceptionNo / 等级中文 / 状态中文 / 升级层级',
    async () => {
      vi.mocked(exceptionService.list).mockResolvedValue([row]);

      renderPage(<ExceptionListPage />, ['exception:view']);

      await waitFor(() => {
        expect(screen.getByText('EXC-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('延误')).toBeInTheDocument();
      expect(screen.getByText('高')).toBeInTheDocument();
      expect(screen.getByText('处理中')).toBeInTheDocument();
      expect(screen.getByText('L1')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '有 exception:assign 时可新建，提交把登记信息交给 create',
    async () => {
      vi.mocked(exceptionService.list).mockResolvedValue([row]);
      vi.mocked(exceptionService.create).mockResolvedValue({ ...row, id: 9 });

      renderPage(<ExceptionListPage />, ['exception:view', 'exception:assign']);

      await screen.findByText('EXC-2026-0001');
      fireEvent.click(await screen.findByText('新建异常'));

      const drawer = document.querySelector('.ant-drawer') as HTMLElement;
      fireEvent.change(within(drawer).getByLabelText('委托单 ID'), { target: { value: '11' } });
      fireEvent.change(within(drawer).getByLabelText('异常描述'), {
        target: { value: '上海港压港' },
      });
      fireEvent.click(within(drawer).getByText(/保\s*存/));

      await waitFor(() => {
        expect(exceptionService.create).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(exceptionService.create).mock.calls[0][0];
      expect(payload.orderId).toBe(11);
      expect(payload.description).toBe('上海港压港');
      // 类型与等级来自表单初始值（DELAY / MEDIUM）
      expect(payload.exceptionType).toBe('DELAY');
      expect(payload.severity).toBe('MEDIUM');
    },
    60000,
  );

  it(
    '无 exception:assign 时不渲染「新建异常」',
    async () => {
      vi.mocked(exceptionService.list).mockResolvedValue([row]);

      renderPage(<ExceptionListPage />, ['exception:view']);

      await screen.findByText('EXC-2026-0001');
      expect(screen.queryByText('新建异常')).toBeNull();
    },
    60000,
  );
});
