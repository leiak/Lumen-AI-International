/**
 * 4.25-T2 — 客户侧运输段列表测试.
 *
 * 用 partial mock 保留 service 导出的枚举标签（automock 会把普通对象也替换掉），
 * 只替换两个 GET 函数。
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalSegmentService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalSegmentService')>();
  return {
    ...actual,
    portalSegmentService: { byOrder: vi.fn(), overall: vi.fn() },
  };
});

import { portalSegmentService } from '../../../services/portalSegmentService';
import SegmentList from '../SegmentList';

const SEGMENTS = [
  {
    id: 11,
    segmentNoLabel: 'SEG-2026-0001',
    orderId: 7,
    segmentMode: 'SEA',
    originId: 101,
    destId: 102,
    carrierId: 9,
    etd: '2026-12-16',
    eta: '2026-12-20',
    segmentStatus: 'PICKED',
  },
];

const OVERALL = {
  orderId: 7,
  overallStatus: 'PARTIAL',
  totalSegments: 2,
  deliveredSegments: 1,
  exceptionSegments: 0,
};

function renderPage(path = '/segments?orderId=7') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/segments" element={<SegmentList />} />
        <Route path="/segments/:id" element={<div>segment detail</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Intermodal/SegmentList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalSegmentService.byOrder).mockResolvedValue(SEGMENTS);
    vi.mocked(portalSegmentService.overall).mockResolvedValue(OVERALL);
  });

  it(
    '无 orderId 时不请求，只显示引导输入',
    async () => {
      renderPage('/segments');

      expect(screen.getByText(/请先输入委托单号/)).toBeInTheDocument();
      expect(portalSegmentService.byOrder).not.toHaveBeenCalled();
      expect(portalSegmentService.overall).not.toHaveBeenCalled();
    },
    60000,
  );

  it(
    'query 带 orderId 时并行取段列表与 overall，并中文化展示',
    async () => {
      renderPage();

      expect(await screen.findByText('SEG-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('海运')).toBeInTheDocument();
      expect(screen.getByText('已提货')).toBeInTheDocument();
      expect(screen.getByText('部分送达')).toBeInTheDocument();
      expect(portalSegmentService.byOrder).toHaveBeenCalledWith(7);
      expect(portalSegmentService.overall).toHaveBeenCalledWith(7);
    },
    60000,
  );

  it(
    '4.40 行内「详情」跳 /segments/{id}',
    async () => {
      renderPage();

      await screen.findByText('SEG-2026-0001');
      fireEvent.click(screen.getByRole('button', { name: '详情' }));
      expect(await screen.findByText('segment detail')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '接口失败时显示错误提示，不渲染空表当成功',
    async () => {
      vi.mocked(portalSegmentService.byOrder).mockRejectedValue(new Error('网络异常'));

      renderPage();

      expect(await screen.findByText(/网络异常/)).toBeInTheDocument();
    },
    60000,
  );
});
