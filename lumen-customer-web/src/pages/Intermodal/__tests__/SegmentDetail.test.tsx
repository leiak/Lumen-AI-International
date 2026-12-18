/**
 * 4.40 — 客户侧运输段详情测试（只读）.
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalSegmentService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalSegmentService')>();
  return {
    ...actual,
    portalSegmentService: { byOrder: vi.fn(), overall: vi.fn(), detail: vi.fn() },
  };
});

import { portalSegmentService } from '../../../services/portalSegmentService';
import SegmentDetail from '../SegmentDetail';

const SEGMENT = {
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
  segmentStatus: 'IN_TRANSIT',
  handoverEventId: null,
  requestId: 'REQ-SEG-1',
  remark: '冷链优先',
};

function renderDetail(path = '/segments/11') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/segments" element={<div>segment list</div>} />
        <Route path="/segments/:id" element={<SegmentDetail />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Intermodal/SegmentDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalSegmentService.detail).mockResolvedValue(SEGMENT);
  });

  it(
    '按 id 取数并渲染段详情全字段（中文化状态/模式）',
    async () => {
      renderDetail();

      expect(await screen.findByText('SEG-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('海运')).toBeInTheDocument();
      expect(screen.getByText('在途')).toBeInTheDocument();
      expect(screen.getByText('冷链优先')).toBeInTheDocument();
      expect(screen.getByText('REQ-SEG-1')).toBeInTheDocument();
      expect(portalSegmentService.detail).toHaveBeenCalledWith(11);
    },
    60000,
  );

  it(
    '非法 id 不请求，显示无效 ID',
    async () => {
      renderDetail('/segments/abc');

      expect(await screen.findByText('无效的段 ID')).toBeInTheDocument();
      expect(portalSegmentService.detail).not.toHaveBeenCalled();
    },
    60000,
  );

  it(
    '接口失败显示错误提示',
    async () => {
      vi.mocked(portalSegmentService.detail).mockRejectedValue(new Error('无权查看该段'));

      renderDetail();

      expect(await screen.findByText(/无权查看该段/)).toBeInTheDocument();
    },
    60000,
  );

  it(
    '返回列表按钮跳回 /segments，且页面无写操作按钮',
    async () => {
      renderDetail();

      await screen.findByText('SEG-2026-0001');
      expect(screen.queryByRole('button', { name: /新建|推进|交接|取消段/ })).toBeNull();
      fireEvent.click(screen.getByRole('button', { name: /返回列表/ }));
      expect(await screen.findByText('segment list')).toBeInTheDocument();
    },
    60000,
  );
});
