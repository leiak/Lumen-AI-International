/**
 * pages/Segment/Detail — RTL 测试（Iteration 4.24, T3）.
 *
 * 按 V51 的 SEGMENT 状态机逐格验证按钮矩阵；`exception` 三条守卫为 system，不出按钮。
 * 同时锁住整体联运状态（overall）、交接记录与责任链（trace）三块只读数据。
 * antd 两字按钮插空格 → 一律用锚定正则。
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
import SegmentDetailPage from '@/pages/Segment/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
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
  segmentStatus: 'PENDING',
};

const ALL_PERMS = [
  'segment:view',
  'segment:create',
  'segment:advance',
  'segment:cancel',
  'segment:handover',
];

const PICK = /^提\s*货$/;
const CANCEL = /^取\s*消$/;
const DEPART = /^发\s*运$/;
const UPDATE = /^更\s*新\s*在\s*途$/;
const ARRIVE = /^到\s*港$/;
const DELIVER = /^交\s*付$/;
const RESUME = /^恢\s*复\s*在\s*途$/;

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<SegmentDetailPage />, perms, {
    initialEntries: ['/segment/segments/11'],
    routePath: '/segment/segments/:id',
  });
}

describe('pages/Segment/Detail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(segmentService.get).mockResolvedValue(base);
    vi.mocked(segmentService.overall).mockResolvedValue({
      orderId: 7,
      overallStatus: 'PARTIAL',
      totalSegments: 2,
      deliveredSegments: 1,
      exceptionSegments: 0,
      segments: [],
    });
    vi.mocked(segmentService.handoversByOrder).mockResolvedValue([]);
    vi.mocked(segmentService.trace).mockResolvedValue({ handoverId: 2, chain: ['A', 'B'] });
  });

  it(
    '渲染段头 / 整体联运状态 / 交接记录',
    async () => {
      vi.mocked(segmentService.handoversByOrder).mockResolvedValue([
        {
          id: 2,
          orderId: 7,
          fromSegmentId: 11,
          toSegmentId: 12,
          handoverType: 'TRANSFER',
          responsibilityParty: 'CARRIER',
          location: '上海港',
        },
      ]);

      renderDetail();

      expect(await screen.findByText('SEG-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('海运')).toBeInTheDocument();
      expect(screen.getByText('部分送达')).toBeInTheDocument();
      expect(screen.getByText('承运人')).toBeInTheDocument();
      expect(screen.getByText('上海港')).toBeInTheDocument();
    },
    60000,
  );

  it(
    'PENDING 显示提货/取消，不显示发运',
    async () => {
      renderDetail();

      await screen.findByText('SEG-2026-0001');
      expect(screen.getByText(PICK)).toBeInTheDocument();
      expect(screen.getByText(CANCEL)).toBeInTheDocument();
      expect(screen.queryByText(DEPART)).toBeNull();
    },
    60000,
  );

  const matrix: Array<{ status: string; show: RegExp[]; hide: RegExp[] }> = [
    { status: 'PICKED', show: [DEPART], hide: [PICK, ARRIVE] },
    { status: 'IN_TRANSIT', show: [UPDATE, ARRIVE], hide: [DEPART, DELIVER] },
    { status: 'ARRIVED', show: [DELIVER], hide: [ARRIVE, RESUME] },
    { status: 'EXCEPTION', show: [RESUME], hide: [PICK, DEPART] },
  ];

  for (const row of matrix) {
    it(
      `${row.status} 只显示合法前置态的动作`,
      async () => {
        vi.mocked(segmentService.get).mockResolvedValue({ ...base, segmentStatus: row.status });

        renderDetail();

        await screen.findByText('SEG-2026-0001');
        for (const re of row.show) expect(screen.getByText(re)).toBeInTheDocument();
        for (const re of row.hide) expect(screen.queryByText(re)).toBeNull();
      },
      60000,
    );
  }

  it(
    'DELIVERED / CANCELLED 无推进动作，段间交接常驻',
    async () => {
      vi.mocked(segmentService.get).mockResolvedValue({ ...base, segmentStatus: 'DELIVERED' });

      renderDetail();

      await screen.findByText('SEG-2026-0001');
      expect(screen.getByText('返回列表')).toBeInTheDocument();
      expect(screen.getByText('段间交接')).toBeInTheDocument();
      for (const re of [PICK, CANCEL, DEPART, UPDATE, ARRIVE, DELIVER, RESUME]) {
        expect(screen.queryByText(re)).toBeNull();
      }
    },
    60000,
  );

  it(
    '点「提货」把 action=pick 交给 advance()',
    async () => {
      vi.mocked(segmentService.advance).mockResolvedValue({ ...base, segmentStatus: 'PICKED' });

      renderDetail();

      fireEvent.click(await screen.findByText(PICK));

      await waitFor(() => {
        expect(segmentService.advance).toHaveBeenCalledWith(11, { action: 'pick' });
      });
    },
    60000,
  );

  it(
    '点「取消」把原因交给 cancel()',
    async () => {
      vi.mocked(segmentService.cancel).mockResolvedValue({ ...base, segmentStatus: 'CANCELLED' });

      renderDetail();

      fireEvent.click(await screen.findByText(CANCEL));
      fireEvent.change(await screen.findByLabelText('取消原因'), {
        target: { value: '客户撤单' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(segmentService.cancel).toHaveBeenCalledWith(11, '客户撤单');
      });
    },
    60000,
  );

  it(
    '点责任链展示 trace 的 chain',
    async () => {
      vi.mocked(segmentService.handoversByOrder).mockResolvedValue([
        { id: 2, orderId: 7, fromSegmentId: 11, toSegmentId: 12, responsibilityParty: 'CARRIER' },
      ]);

      renderDetail();

      fireEvent.click(await screen.findByText('责任链'));

      expect(await screen.findByText('A → B')).toBeInTheDocument();
      expect(segmentService.trace).toHaveBeenCalledWith(2);
    },
    60000,
  );

  it(
    '无 segment:advance 时 PENDING 不显示「提货」',
    async () => {
      renderDetail(['segment:view', 'segment:cancel']);

      await screen.findByText('SEG-2026-0001');
      expect(screen.queryByText(PICK)).toBeNull();
    },
    60000,
  );
});
