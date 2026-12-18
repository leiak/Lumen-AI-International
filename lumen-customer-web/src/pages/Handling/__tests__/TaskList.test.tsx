/**
 * 4.25-T3 — 客户侧转运任务列表测试.
 * 只读：不出现任何建单/推进按钮。
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalHandlingService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalHandlingService')>();
  return { ...actual, portalHandlingService: { byOrder: vi.fn() } };
});

import { portalHandlingService } from '../../../services/portalHandlingService';
import TaskList from '../TaskList';

const TASKS = [
  {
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
  },
];

function renderPage(path = '/handling?orderId=7') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/handling" element={<TaskList />} />
        <Route path="/handling/:id" element={<div>handling detail</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Handling/TaskList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalHandlingService.byOrder).mockResolvedValue(TASKS);
  });

  it(
    '无 orderId 时不请求，只显示引导输入',
    async () => {
      renderPage('/handling');

      expect(screen.getByText(/请先输入委托单号/)).toBeInTheDocument();
      expect(portalHandlingService.byOrder).not.toHaveBeenCalled();
    },
    60000,
  );

  it(
    'query 带 orderId 时取数并中文化展示，且无写操作按钮',
    async () => {
      renderPage();

      expect(await screen.findByText('TS-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('公路')).toBeInTheDocument();
      expect(screen.getByText('装卸中')).toBeInTheDocument();
      expect(screen.getByText('2026-12-16T09:00:00')).toBeInTheDocument();
      expect(portalHandlingService.byOrder).toHaveBeenCalledWith(7);
      expect(screen.queryByText(/新建|派工|完成|取消/)).toBeNull();
    },
    60000,
  );

  it(
    '4.40 行内「详情」跳 /handling/{id}',
    async () => {
      renderPage();

      await screen.findByText('TS-2026-0001');
      fireEvent.click(screen.getByRole('button', { name: '详情' }));
      expect(await screen.findByText('handling detail')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '接口失败时显示错误提示',
    async () => {
      vi.mocked(portalHandlingService.byOrder).mockRejectedValue(new Error('服务不可用'));

      renderPage();

      expect(await screen.findByText(/服务不可用/)).toBeInTheDocument();
    },
    60000,
  );
});
