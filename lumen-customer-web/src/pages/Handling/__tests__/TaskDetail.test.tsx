/**
 * 4.40 — 客户侧转运任务详情测试（只读）.
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalHandlingService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalHandlingService')>();
  return { ...actual, portalHandlingService: { byOrder: vi.fn(), task: vi.fn() } };
});

import { portalHandlingService } from '../../../services/portalHandlingService';
import TaskDetail from '../TaskDetail';

const TASK = {
  id: 21,
  taskNo: 'TSK-2026-0001',
  orderId: 7,
  fromSegmentId: 11,
  toSegmentId: 12,
  transitHubId: 21,
  tsMode: 'TRUCK',
  tsStatus: 'LOADING',
  resourceId: 5,
  plannedAt: '2026-12-16T09:00:00',
  actualAt: '2026-12-16T09:20:00',
  requestId: 'REQ-TASK-1',
  remark: '优先装卸',
};

function renderDetail(path = '/handling/21') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/handling" element={<div>handling list</div>} />
        <Route path="/handling/:id" element={<TaskDetail />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Handling/TaskDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalHandlingService.task).mockResolvedValue(TASK);
  });

  it(
    '按 id 取数并渲染任务详情全字段（中文化状态/方式）',
    async () => {
      renderDetail();

      expect(await screen.findByText('TSK-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('公路')).toBeInTheDocument();
      expect(screen.getByText('装卸中')).toBeInTheDocument();
      expect(screen.getByText('优先装卸')).toBeInTheDocument();
      expect(screen.getByText('REQ-TASK-1')).toBeInTheDocument();
      expect(portalHandlingService.task).toHaveBeenCalledWith(21);
    },
    60000,
  );

  it(
    '非法 id 不请求，显示无效 ID',
    async () => {
      renderDetail('/handling/abc');

      expect(await screen.findByText('无效的任务 ID')).toBeInTheDocument();
      expect(portalHandlingService.task).not.toHaveBeenCalled();
    },
    60000,
  );

  it(
    '接口失败显示错误提示',
    async () => {
      vi.mocked(portalHandlingService.task).mockRejectedValue(new Error('无权查看该任务'));

      renderDetail();

      expect(await screen.findByText(/无权查看该任务/)).toBeInTheDocument();
    },
    60000,
  );

  it(
    '返回列表按钮跳回 /handling，且页面无写操作按钮',
    async () => {
      renderDetail();

      await screen.findByText('TSK-2026-0001');
      expect(screen.queryByRole('button', { name: /新建|派工|推进|取消任务/ })).toBeNull();
      fireEvent.click(screen.getByRole('button', { name: /返回列表/ }));
      expect(await screen.findByText('handling list')).toBeInTheDocument();
    },
    60000,
  );
});
