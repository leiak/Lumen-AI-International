/**
 * pages/Segment/List — RTL 测试（Iteration 4.24, T3）.
 *
 * 锁三件事：
 *   1. 段行渲染 segmentNoLabel / 运输模式中文 / 状态中文 / 起终点 / ETD-ETA；
 *   2. 有 `segment:create` 才显示「新建运输段」，提交把载荷交给 create()；
 *   3. 状态/委托单/模式过滤走 service 的 query 参数。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/segment/segment', () => ({
  segmentService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    advance: vi.fn(),
    cancel: vi.fn(),
    handover: vi.fn(),
    handoversByOrder: vi.fn(),
    overall: vi.fn(),
    trace: vi.fn(),
  },
  default: {},
}));

import { segmentService } from '@/services/segment/segment';
import SegmentListPage from '@/pages/Segment/List';
import { renderPage } from '@/test/renderPage';

const picked = {
  id: 11,
  segmentNoLabel: 'SEG-2026-0001',
  orderId: 7,
  segmentNo: 1,
  segmentMode: 'SEA',
  originId: 101,
  destId: 102,
  carrierId: 9,
  etd: '2026-12-16',
  eta: '2026-12-20',
  segmentStatus: 'PICKED',
};

describe('pages/Segment/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it(
    '渲染单号 / 模式中文 / 状态中文 / 起终点 / 船期',
    async () => {
      vi.mocked(segmentService.list).mockResolvedValue([picked]);

      renderPage(<SegmentListPage />, ['segment:view']);

      await waitFor(() => {
        expect(screen.getByText('SEG-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('海运')).toBeInTheDocument();
      expect(screen.getByText('已提货')).toBeInTheDocument();
      expect(screen.getByText('101')).toBeInTheDocument();
      expect(screen.getByText('102')).toBeInTheDocument();
      expect(screen.getByText('2026-12-16')).toBeInTheDocument();
      expect(screen.getByText('2026-12-20')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '有 segment:create 时可新建，提交把载荷交给 create()',
    async () => {
      vi.mocked(segmentService.list).mockResolvedValue([picked]);
      vi.mocked(segmentService.create).mockResolvedValue(picked);

      renderPage(<SegmentListPage />, ['segment:view', 'segment:create']);

      fireEvent.click(await screen.findByText('新建运输段'));
      fireEvent.change(await screen.findByLabelText('关联委托单'), { target: { value: '7' } });
      // 运输模式用 Select，默认 SEA，不改它即可验证默认载荷
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(segmentService.create).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(segmentService.create).mock.calls[0][0];
      expect(payload.orderId).toBe(7);
      expect(payload.segmentMode).toBe('SEA');
    },
    60000,
  );

  it(
    '无 segment:create 时不渲染「新建运输段」',
    async () => {
      vi.mocked(segmentService.list).mockResolvedValue([picked]);

      renderPage(<SegmentListPage />, ['segment:view']);

      await screen.findByText('SEG-2026-0001');
      expect(screen.queryByText('新建运输段')).toBeNull();
    },
    60000,
  );

  it(
    'URL 带 ?orderId=7 时首屏 list 以 orderId=7 过滤（4.38 深链预填）',
    async () => {
      vi.mocked(segmentService.list).mockResolvedValue([picked]);

      renderPage(<SegmentListPage />, ['segment:view'], {
        initialEntries: ['/segment/segments?orderId=7'],
      });

      await waitFor(() => {
        expect(segmentService.list).toHaveBeenCalledWith(expect.objectContaining({ orderId: 7 }));
      });
      expect(await screen.findByText('SEG-2026-0001')).toBeInTheDocument();
    },
    60000,
  );

  it(
    'URL 的 orderId 非法时忽略、不传数值过滤',
    async () => {
      vi.mocked(segmentService.list).mockResolvedValue([picked]);

      renderPage(<SegmentListPage />, ['segment:view'], {
        initialEntries: ['/segment/segments?orderId=abc'],
      });

      await waitFor(() => {
        expect(segmentService.list).toHaveBeenCalled();
      });
      const query = vi.mocked(segmentService.list).mock.calls[0]?.[0];
      expect(query?.orderId).toBeUndefined();
    },
    60000,
  );
});
