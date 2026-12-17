/**
 * services/reverse/reverse.ts — HTTP surface lock (Iteration 4.24, T2).
 *
 * 16 个管理端点。`GET /reverse/requests` 与 `GET /reverse/orders` 在 T1 把
 * 强制的 customerId / requestId 改成可选并加了 status；本客户端据此支持全量列表。
 * DecisionRequest = {approverId, reason}；RefundRequest = {amount}。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const request = { get, post, put: vi.fn(), delete: vi.fn() };
  return { request, default: request, ApiError: class extends Error {} };
});

import { request } from '@/services/request';
import { reverseService } from '@/services/reverse/reverse';

describe('reverseService', () => {
  beforeEach(() => vi.clearAllMocks());

  it('listRequests() GETs /reverse/requests with status + customerId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, returnNo: 'RTN-1' }]);

    const rows = await reverseService.listRequests({ status: 'APPROVED', customerId: 9 });

    expect(request.get).toHaveBeenCalledWith('/reverse/requests', {
      params: { status: 'APPROVED', customerId: 9 },
    });
    expect(rows[0].returnNo).toBe('RTN-1');
  });

  it('listOrders() GETs /reverse/orders with status + requestId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 2, returnOrderNo: 'RTO-1' }]);

    const rows = await reverseService.listOrders({ status: 'RECEIVED', requestId: 5 });

    expect(request.get).toHaveBeenCalledWith('/reverse/orders', {
      params: { status: 'RECEIVED', requestId: 5 },
    });
    expect(rows[0].returnOrderNo).toBe('RTO-1');
  });

  it('exportRequests() GETs /reverse/requests/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await reverseService.exportRequests('pdf', { status: 'APPROVED', customerId: 9 });

    expect(request.get).toHaveBeenCalledWith('/reverse/requests/export', {
      params: { status: 'APPROVED', customerId: 9, format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('exportOrders() GETs /reverse/orders/export as blob with requestId + format', async () => {
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await reverseService.exportOrders('xlsx', { requestId: 5 });

    expect(request.get).toHaveBeenCalledWith('/reverse/orders/export', {
      params: { requestId: 5, format: 'xlsx' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('list() drops blank filters', async () => {
    vi.mocked(request.get).mockResolvedValue([]);

    await reverseService.listRequests({ status: '  ' });
    await reverseService.listOrders({ requestId: undefined });

    expect(request.get).toHaveBeenNthCalledWith(1, '/reverse/requests', { params: {} });
    expect(request.get).toHaveBeenNthCalledWith(2, '/reverse/orders', { params: {} });
  });

  it('request lifecycle endpoints', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });
    vi.mocked(request.post).mockResolvedValue({ id: 3 });
    const decision = { approverId: 4, reason: '同意' };

    await reverseService.getRequest(3);
    await reverseService.createRequest({ customerId: 9, orderId: 7, returnType: 'QUALITY' });
    await reverseService.submit(3);
    await reverseService.approve(3, decision);
    await reverseService.reject(3, decision);
    await reverseService.dispatch(3);
    await reverseService.refund(3, 120.5);
    await reverseService.close(3);
    await reverseService.rejectShipment(3, '破损拒收');

    expect(request.get).toHaveBeenCalledWith('/reverse/requests/3');
    expect(request.post).toHaveBeenNthCalledWith(1, '/reverse/requests', {
      customerId: 9,
      orderId: 7,
      returnType: 'QUALITY',
    });
    expect(request.post).toHaveBeenNthCalledWith(2, '/reverse/requests/3/submit');
    expect(request.post).toHaveBeenNthCalledWith(3, '/reverse/requests/3/approve', decision);
    expect(request.post).toHaveBeenNthCalledWith(4, '/reverse/requests/3/reject', decision);
    expect(request.post).toHaveBeenNthCalledWith(5, '/reverse/requests/3/dispatch');
    expect(request.post).toHaveBeenNthCalledWith(6, '/reverse/requests/3/refund', {
      amount: 120.5,
    });
    expect(request.post).toHaveBeenNthCalledWith(7, '/reverse/requests/3/close');
    expect(request.post).toHaveBeenNthCalledWith(8, '/reverse/requests/3/reject-shipment', {
      reason: '破损拒收',
    });
  });

  it('order read/write endpoints', async () => {
    vi.mocked(request.get).mockResolvedValue([]);
    vi.mocked(request.post).mockResolvedValue({ id: 5 });
    const items = [{ sku: 'SKU-1', qty: 2, batchNo: 'B1' }];

    await reverseService.getOrder(5);
    await reverseService.items(5);
    await reverseService.inspections(5);
    await reverseService.receive(5, items);
    await reverseService.inspect(5, 8);
    await reverseService.dispose(5, { result: 'OK', disposition: 'RESTOCK', items: [] });
    await reverseService.closeOrder(5);

    expect(request.get).toHaveBeenNthCalledWith(1, '/reverse/orders/5');
    expect(request.get).toHaveBeenNthCalledWith(2, '/reverse/orders/5/items');
    expect(request.get).toHaveBeenNthCalledWith(3, '/reverse/orders/5/inspections');
    expect(request.post).toHaveBeenNthCalledWith(1, '/reverse/orders/5/receive', { items });
    expect(request.post).toHaveBeenNthCalledWith(2, '/reverse/orders/5/inspect', {
      inspectedBy: 8,
    });
    expect(request.post).toHaveBeenNthCalledWith(3, '/reverse/orders/5/dispose', {
      result: 'OK',
      disposition: 'RESTOCK',
      items: [],
    });
    expect(request.post).toHaveBeenNthCalledWith(4, '/reverse/orders/5/close');
  });
});
