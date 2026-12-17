/**
 * pages/Handling/List — 导出按钮测试（Iteration 4.32, T3）.
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/handling/handling', () => ({
  handlingService: {
    listTasks: vi.fn(),
    createTask: vi.fn(),
    exportTasks: vi.fn(),
  },
  default: {},
}));

import { handlingService } from '@/services/handling/handling';
import HandlingListPage from '@/pages/Handling/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 1,
  taskNo: 'HT-2026-0001',
  orderId: 11,
  tsMode: 'TRANSSHIP',
  tsStatus: 'PENDING',
};

describe('pages/Handling/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(handlingService.listTasks).mockResolvedValue([row] as never);
    vi.mocked(handlingService.exportTasks).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 handling:view 渲染导出按钮，点 Excel 调 exportTasks(xlsx, query)',
    async () => {
      renderPage(<HandlingListPage />, ['handling:view']);

      await waitFor(() => expect(screen.getByText('HT-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 PDF')).toBeInTheDocument();
      fireEvent.click(screen.getByText('导出 Excel'));

      await waitFor(() => expect(handlingService.exportTasks).toHaveBeenCalledTimes(1));
      expect(handlingService.exportTasks).toHaveBeenCalledWith('xlsx', expect.any(Object));
    },
    60000,
  );

  it(
    '无 handling:view 不渲染导出按钮',
    async () => {
      renderPage(<HandlingListPage />, ['handling:create']);

      await waitFor(() => expect(screen.getByText('HT-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
