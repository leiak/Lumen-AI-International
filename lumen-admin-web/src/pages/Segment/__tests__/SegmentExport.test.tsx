/**
 * pages/Segment/List — 导出按钮测试（Iteration 4.32, T3）.
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/segment/segment', () => ({
  segmentService: {
    list: vi.fn(),
    create: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

import { segmentService } from '@/services/segment/segment';
import SegmentListPage from '@/pages/Segment/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 1,
  segmentNoLabel: 'SEG-01',
  orderId: 11,
  segmentMode: 'OCEAN',
  segmentStatus: 'IN_TRANSIT',
};

describe('pages/Segment/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(segmentService.list).mockResolvedValue([row] as never);
    vi.mocked(segmentService.export).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 segment:view 渲染导出按钮，点 PDF 调 export(pdf, query)',
    async () => {
      renderPage(<SegmentListPage />, ['segment:view']);

      await waitFor(() => expect(screen.getByText('SEG-01')).toBeInTheDocument());
      expect(screen.getByText('导出 Excel')).toBeInTheDocument();
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(segmentService.export).toHaveBeenCalledTimes(1));
      expect(segmentService.export).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    '无 segment:view 不渲染导出按钮',
    async () => {
      renderPage(<SegmentListPage />, ['segment:create']);

      await waitFor(() => expect(screen.getByText('SEG-01')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
