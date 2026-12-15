/**
 * pages/Reverse/Detail — RTL 测试（Iteration 4.24, T5）.
 *
 * 按 V53 的 RETURN_REQUEST 状态机逐格验证按钮矩阵（规格 §3.3）。
 * `RETURN_ORDER` 的中间处置态由 dispose 内部驱动，页面只读展示明细与质检记录。
 * antd 两字按钮插空格 → 一律锚定正则，避免命中状态 Tag。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/reverse/reverse', () => ({
  reverseService: {
    listRequests: vi.fn(),
    getRequest: vi.fn(),
    createRequest: vi.fn(),
    submit: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    dispatch: vi.fn(),
    receive: vi.fn(),
    inspect: vi.fn(),
    dispose: vi.fn(),
    refund: vi.fn(),
    close: vi.fn(),
    rejectShipment: vi.fn(),
    getOrder: vi.fn(),
    listOrders: vi.fn(),
    items: vi.fn(),
    inspections: vi.fn(),
    closeOrder: vi.fn(),
  },
  default: {},
}));

import { reverseService } from '@/services/reverse/reverse';
import ReverseDetailPage from '@/pages/Reverse/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 5,
  returnNo: 'RTN-2026-0001',
  customerId: 9,
  orderId: 7,
  returnType: 'QUALITY',
  reason: '破损',
  returnQty: 2,
  requestStatus: 'DRAFT',
};

const order = {
  id: 8,
  returnOrderNo: 'RTO-2026-0001',
  requestRef: 5,
  originType: 'RETURN',
  returnOrderStatus: 'PENDING_RECEIVE',
  returnFreight: 30,
  refundAmount: 0,
};

const ALL_PERMS = [
  'reverse:view',
  'reverse:request',
  'reverse:approve',
  'reverse:receive',
  'reverse:dispose',
];

const SUBMIT = /^提\s*交\s*审\s*批$/;
const APPROVE = /^审\s*批\s*通\s*过$/;
const REJECT = /^驳\s*回$/;
const DISPATCH = /^下\s*发\s*退\s*货\s*指\s*令$/;
const RECEIVE = /^收\s*货\s*验\s*收$/;
const REJECT_SHIPMENT = /^拒\s*收$/;
const INSPECT = /^质\s*检$/;
const DISPOSE = /^质\s*检\s*处\s*置$/;
const REFUND = /^退\s*费\s*核\s*销$/;
const CLOSE = /^关\s*单$/;

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<ReverseDetailPage />, perms, {
    initialEntries: ['/reverse/requests/5'],
    routePath: '/reverse/requests/:id',
  });
}

describe('pages/Reverse/Detail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(reverseService.getRequest).mockResolvedValue(base);
    vi.mocked(reverseService.listOrders).mockResolvedValue([order]);
    vi.mocked(reverseService.items).mockResolvedValue([
      { id: 1, returnOrderId: 8, sku: 'SKU-1', qty: 2, batchNo: 'B1' },
    ]);
    vi.mocked(reverseService.inspections).mockResolvedValue([
      { id: 2, returnOrderId: 8, result: 'OK', disposition: 'RESTOCK' },
    ]);
  });

  it(
    '渲染申请头 / 逆向单 / 明细 / 质检记录',
    async () => {
      renderDetail();

      expect(await screen.findByText('RTN-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('质量问题')).toBeInTheDocument();
      expect(screen.getByText('RTO-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('SKU-1')).toBeInTheDocument();
      expect(screen.getByText('B1')).toBeInTheDocument();
      expect(screen.getByText('RESTOCK')).toBeInTheDocument();
    },
    60000,
  );

  const matrix: Array<{ status: string; show: RegExp[]; hide: RegExp[] }> = [
    { status: 'DRAFT', show: [SUBMIT], hide: [APPROVE, CLOSE] },
    { status: 'PENDING_APPROVAL', show: [APPROVE, REJECT], hide: [SUBMIT, DISPATCH] },
    { status: 'APPROVED', show: [DISPATCH], hide: [APPROVE, RECEIVE] },
    { status: 'EXECUTING', show: [RECEIVE, REJECT_SHIPMENT], hide: [INSPECT, DISPATCH] },
    { status: 'RECEIVED', show: [INSPECT], hide: [RECEIVE, DISPOSE] },
    { status: 'INSPECTING', show: [DISPOSE], hide: [INSPECT, REFUND] },
    { status: 'PROCESSED', show: [REFUND, CLOSE], hide: [DISPOSE] },
    { status: 'REFUNDED', show: [CLOSE], hide: [REFUND] },
    { status: 'REJECTED', show: [CLOSE], hide: [APPROVE, SUBMIT] },
    { status: 'CLOSED', show: [], hide: [SUBMIT, APPROVE, REFUND, CLOSE] },
  ];

  for (const row of matrix) {
    it(
      `${row.status} 只显示合法前置态的动作`,
      async () => {
        vi.mocked(reverseService.getRequest).mockResolvedValue({
          ...base,
          requestStatus: row.status,
        });

        renderDetail();

        await screen.findByText('RTN-2026-0001');
        for (const re of row.show) expect(screen.getByText(re)).toBeInTheDocument();
        for (const re of row.hide) expect(screen.queryByText(re)).toBeNull();
      },
      60000,
    );
  }

  it(
    'DRAFT 点「提交审批」调用 submit()',
    async () => {
      vi.mocked(reverseService.submit).mockResolvedValue({
        ...base,
        requestStatus: 'PENDING_APPROVAL',
      });

      renderDetail();

      fireEvent.click(await screen.findByText(SUBMIT));

      await waitFor(() => {
        expect(reverseService.submit).toHaveBeenCalledWith(5);
      });
    },
    60000,
  );

  it(
    '审批通过把决策交给 approve()',
    async () => {
      vi.mocked(reverseService.getRequest).mockResolvedValue({
        ...base,
        requestStatus: 'PENDING_APPROVAL',
      });
      vi.mocked(reverseService.approve).mockResolvedValue({ ...base, requestStatus: 'APPROVED' });

      renderDetail();

      fireEvent.click(await screen.findByText(APPROVE));
      fireEvent.change(await screen.findByLabelText('审批人 ID'), { target: { value: '4' } });
      fireEvent.change(await screen.findByLabelText('审批意见'), {
        target: { value: '同意退货' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(reverseService.approve).toHaveBeenCalledWith(5, {
          approverId: 4,
          reason: '同意退货',
        });
      });
    },
    60000,
  );

  it(
    'EXECUTING 点「拒收」把原因交给 rejectShipment()',
    async () => {
      vi.mocked(reverseService.getRequest).mockResolvedValue({
        ...base,
        requestStatus: 'EXECUTING',
      });
      vi.mocked(reverseService.rejectShipment).mockResolvedValue(undefined);

      renderDetail();

      fireEvent.click(await screen.findByText(REJECT_SHIPMENT));
      fireEvent.change(await screen.findByLabelText('拒收原因'), {
        target: { value: '货不对板' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(reverseService.rejectShipment).toHaveBeenCalledWith(5, '货不对板');
      });
    },
    60000,
  );

  it(
    'PROCESSED 点「退费核销」把金额交给 refund()',
    async () => {
      vi.mocked(reverseService.getRequest).mockResolvedValue({
        ...base,
        requestStatus: 'PROCESSED',
      });
      vi.mocked(reverseService.refund).mockResolvedValue({
        ...base,
        requestStatus: 'REFUNDED',
      });

      renderDetail();

      fireEvent.click(await screen.findByText(REFUND));
      fireEvent.change(await screen.findByLabelText('退费金额'), { target: { value: '120.5' } });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(reverseService.refund).toHaveBeenCalledWith(5, 120.5);
      });
    },
    60000,
  );

  it(
    '无 reverse:dispose 时 PROCESSED 不显示「退费核销」与「关单」',
    async () => {
      vi.mocked(reverseService.getRequest).mockResolvedValue({
        ...base,
        requestStatus: 'PROCESSED',
      });

      renderDetail(['reverse:view', 'reverse:request']);

      await screen.findByText('RTN-2026-0001');
      expect(screen.queryByText(REFUND)).toBeNull();
      expect(screen.queryByText(CLOSE)).toBeNull();
    },
    60000,
  );
});
