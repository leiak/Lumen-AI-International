/**
 * services/procurement/request.ts — HTTP surface lock (Iteration 4.21, T2).
 *
 * 覆盖申请端点：list / get / create / submit / approve / reject / convert。
 * 审批与驳回共用 `DecisionRequest{approverId, approvalLevel, reason}`；
 * 转单 `ConvertRequest{supplierId, contractId, eta, remark}`。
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
import { purchaseRequestService } from '@/services/procurement/request';

describe('purchaseRequestService', () => {
  it('list() GETs /procurement/requests with the status filter', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, prNo: 'PR-1', requestStatus: 'DRAFT' }]);

    const rows = await purchaseRequestService.list('DRAFT');

    expect(request.get).toHaveBeenCalledWith('/procurement/requests', { params: { status: 'DRAFT' } });
    expect(rows[0].prNo).toBe('PR-1');
  });

  it('list() omits status when not supplied', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await purchaseRequestService.list();

    expect(request.get).toHaveBeenCalledWith('/procurement/requests', { params: {} });
  });

  it('get() GETs /procurement/requests/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 4, items: [] });

    await purchaseRequestService.get(4);

    expect(request.get).toHaveBeenCalledWith('/procurement/requests/4');
  });

  it('create() POSTs the payload including items', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4, prNo: 'PR-4' });
    const body = {
      requestId: 'REQ-2026-0001',
      requestedBy: 7,
      reqType: 'SPOT',
      budgetAmount: 50000,
      currencyCode: 'CNY',
      remark: '补货',
      items: [{ sku: 'SKU-1', itemName: '托盘', qty: 10, unitPrice: 120, uom: 'PCS' }],
    };

    const created = await purchaseRequestService.create(body);

    expect(request.post).toHaveBeenCalledWith('/procurement/requests', body);
    expect(created.prNo).toBe('PR-4');
  });

  it('submit() POSTs to /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4, requestStatus: 'PENDING_APPROVAL' });

    await purchaseRequestService.submit(4);

    expect(request.post).toHaveBeenCalledWith('/procurement/requests/4/submit');
  });

  it('approve() POSTs the decision body to /{id}/approve', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4, requestStatus: 'APPROVED' });
    const decision = { approverId: 9, approvalLevel: 'DIRECTOR', reason: '预算内' };

    await purchaseRequestService.approve(4, decision);

    expect(request.post).toHaveBeenCalledWith('/procurement/requests/4/approve', decision);
  });

  it('reject() POSTs the decision body to /{id}/reject', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4, requestStatus: 'REJECTED' });
    const decision = { approverId: 9, approvalLevel: 'MANAGER', reason: '超预算' };

    await purchaseRequestService.reject(4, decision);

    expect(request.post).toHaveBeenCalledWith('/procurement/requests/4/reject', decision);
  });

  it('convert() POSTs the convert body to /{id}/convert and returns the PO', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 11, poNo: 'PO-11' });
    const body = { supplierId: 3, contractId: 2, eta: '2026-12-30', remark: '一申请一单' };

    const po = await purchaseRequestService.convert(4, body);

    expect(request.post).toHaveBeenCalledWith('/procurement/requests/4/convert', body);
    expect(po.poNo).toBe('PO-11');
  });
});
