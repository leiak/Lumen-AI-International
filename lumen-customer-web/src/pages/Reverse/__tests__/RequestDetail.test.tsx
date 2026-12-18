/**
 * 4.25-T4 — 客户侧退货申请详情测试.
 * myRequest + myOrder 两个只读端点；客户侧无 inspections 端点，不臆造质检表。
 */

import { render, screen } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalReverseService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalReverseService')>();
  return {
    ...actual,
    portalReverseService: {
      myRequests: vi.fn(), myRequest: vi.fn(), myOrder: vi.fn(), myInspections: vi.fn(),
    },
  };
});

import { portalReverseService } from '../../../services/portalReverseService';
import RequestDetail from '../RequestDetail';

const REQUEST = {
  id: 5,
  returnNo: 'RTN-2026-0001',
  customerId: 9,
  orderId: 7,
  returnType: 'QUALITY',
  reason: '破损',
  returnQty: 2,
  requestStatus: 'PROCESSED',
  approverId: 4,
  decisionAt: '2026-12-14T10:00:00',
};

const ORDER = {
  id: 8,
  returnOrderNo: 'RTO-2026-0001',
  requestRef: 5,
  originType: 'RETURN',
  returnOrderStatus: 'RESTOCKED',
  returnFreight: 30,
  refundAmount: 120.5,
  items: [
    { id: 1, returnOrderId: 8, sku: 'SKU-1', qty: 2, batchNo: 'B1', disposition: 'RESTOCK' },
  ],
};

function renderDetail(path = '/returns/5') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/returns/:id" element={<RequestDetail />} />
        <Route path="/returns" element={<div>return list</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Reverse/RequestDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalReverseService.myRequest).mockResolvedValue(REQUEST);
    vi.mocked(portalReverseService.myOrder).mockResolvedValue(ORDER);
    vi.mocked(portalReverseService.myInspections).mockResolvedValue([]);
  });

  it(
    '渲染申请头 / 逆向单 / 明细，状态中文化',
    async () => {
      renderDetail();

      expect(await screen.findByText('RTN-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('质量问题')).toBeInTheDocument();
      expect(screen.getByText('已处置')).toBeInTheDocument();
      expect(screen.getByText('RTO-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('已退库')).toBeInTheDocument();
      expect(screen.getByText('SKU-1')).toBeInTheDocument();
      expect(screen.getByText('B1')).toBeInTheDocument();
      expect(portalReverseService.myRequest).toHaveBeenCalledWith(5);
      expect(portalReverseService.myOrder).toHaveBeenCalledWith(5);
    },
    60000,
  );

  it(
    '按 id 取数：换一个路由 id 就请求另一个申请',
    async () => {
      renderDetail('/returns/6');

      expect(await screen.findByText('RTN-2026-0001')).toBeInTheDocument();
      expect(portalReverseService.myRequest).toHaveBeenCalledWith(6);
      expect(portalReverseService.myOrder).toHaveBeenCalledWith(6);
    },
    60000,
  );

  it(
    '只读页面不出现审批/退费/关单/提交按钮',
    async () => {
      renderDetail();

      await screen.findByText('RTN-2026-0001');
      // 锚定动作按钮：Descriptions 里的「审批人 ID / 审批时间」是只读字段
      expect(
        screen.queryByText(/^审批通过$|^退费核销$|^关单$|^提交审批$|^收货验收$/),
      ).toBeNull();
    },
    60000,
  );

  it(
    '4.40 有逆向单时并行取质检记录并渲染「质检记录」表',
    async () => {
      vi.mocked(portalReverseService.myInspections).mockResolvedValue([
        { id: 3, returnOrderId: 8, inspectedBy: 4, result: 'PASS', disposition: 'RESTOCKED', remark: '外观完好' },
      ]);

      renderDetail();

      expect(await screen.findByText('质检记录')).toBeInTheDocument();
      expect(screen.getByText('PASS')).toBeInTheDocument();
      expect(screen.getByText('外观完好')).toBeInTheDocument();
      expect(portalReverseService.myInspections).toHaveBeenCalledWith(8);
    },
    60000,
  );

  it(
    '4.40 无质检记录时显示空态，不影响主详情',
    async () => {
      renderDetail();

      expect(await screen.findByText('RTN-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('质检记录')).toBeInTheDocument();
      expect(screen.getByText('暂无质检记录')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '接口失败时显示错误提示',
    async () => {
      vi.mocked(portalReverseService.myRequest).mockRejectedValue(new Error('无权查看该退货单'));

      renderDetail();

      expect(await screen.findByText(/无权查看该退货单/)).toBeInTheDocument();
    },
    60000,
  );
});
