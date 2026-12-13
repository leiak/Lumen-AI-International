/**
 * services/procurement/order.ts — HTTP surface lock (Iteration 4.21, T2).
 *
 * 覆盖订单端点：list / get / submit / confirm / cancel / receive / close。
 * 收货按 SKU 行提交 `{sku, qty, qualityStatus, remark}`；取消需 `reason`。
 */

import { describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const put = vi.fn();
  const del = vi.fn();
  const request = { get, post, put, delete: del };
  return { request, default: request, ApiError: class extends Error {} };
});

import { request } from '@/services/request';
import { purchaseOrderService } from '@/services/procurement/order';

describe('purchaseOrderService', () => {
  it('list() GETs /procurement/orders with supplierId + status filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, poNo: 'PO-1', poStatus: 'CONFIRMED' }]);

    const rows = await purchaseOrderService.list({ supplierId: 3, status: 'CONFIRMED' });

    expect(request.get).toHaveBeenCalledWith('/procurement/orders', {
      params: { supplierId: 3, status: 'CONFIRMED' },
    });
    expect(rows[0].poNo).toBe('PO-1');
  });

  it('list() sends empty params when no filter is given', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await purchaseOrderService.list();

    expect(request.get).toHaveBeenCalledWith('/procurement/orders', { params: {} });
  });

  it('list() drops an undefined status but keeps supplierId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await purchaseOrderService.list({ supplierId: 3 });

    expect(request.get).toHaveBeenCalledWith('/procurement/orders', { params: { supplierId: 3 } });
  });

  it('get() GETs /procurement/orders/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 8, items: [] });

    await purchaseOrderService.get(8);

    expect(request.get).toHaveBeenCalledWith('/procurement/orders/8');
  });

  it('submit() POSTs to /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 8, poStatus: 'SUBMITTED' });

    await purchaseOrderService.submit(8);

    expect(request.post).toHaveBeenCalledWith('/procurement/orders/8/submit');
  });

  it('confirm() POSTs to /{id}/confirm', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 8, poStatus: 'CONFIRMED' });

    await purchaseOrderService.confirm(8);

    expect(request.post).toHaveBeenCalledWith('/procurement/orders/8/confirm');
  });

  it('cancel() POSTs the reason to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 8, poStatus: 'CANCELLED' });

    await purchaseOrderService.cancel(8, '供应商断货');

    expect(request.post).toHaveBeenCalledWith('/procurement/orders/8/cancel', { reason: '供应商断货' });
  });

  it('receive() POSTs the receive body with per-SKU lines', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 8, poStatus: 'PARTIAL_RECEIVED' });
    const body = {
      receivedBy: 5,
      remark: '首批到货',
      lines: [{ sku: 'SKU-1', qty: 4, qualityStatus: 'QUALIFIED', remark: '' }],
    };

    const updated = await purchaseOrderService.receive(8, body);

    expect(request.post).toHaveBeenCalledWith('/procurement/orders/8/receive', body);
    expect(updated.poStatus).toBe('PARTIAL_RECEIVED');
  });

  it('close() POSTs to /{id}/close', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 8, poStatus: 'CLOSED' });

    await purchaseOrderService.close(8);

    expect(request.post).toHaveBeenCalledWith('/procurement/orders/8/close');
  });
});
