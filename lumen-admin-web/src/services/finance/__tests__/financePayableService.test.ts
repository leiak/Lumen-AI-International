/**
 * services/finance/financePayableService — wire contract (Iteration 4.45).
 *
 * Locks the 5 endpoints of backend `PayableController`:
 *   GET  /finance/payables?status=&supplierId=
 *   GET  /finance/payables/{id}
 *   POST /finance/payables/{id}/approve|pay|cancel
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const request = { get, post, put: vi.fn(), delete: vi.fn() };
  return {
    request,
    default: request,
    PageResult: class {},
    ApiEnvelope: class {},
    ApiError: class extends Error {},
  };
});

import { request } from '@/services/request';
import { financePayableService } from '@/services/finance/financePayableService';

const payable = {
  id: 1,
  payableNo: 'AP-20261219-0001',
  poId: 7,
  supplierId: 3,
  amount: 12500.5,
  currencyCode: 'CNY',
  status: 'OPEN',
  approvedAt: null,
  paidAt: null,
  cancelReason: null,
  remark: 'po 7 received',
  createdAt: '2026-12-19T09:00:00',
};

describe('financePayableService', () => {
  beforeEach(() => {
    vi.mocked(request.get).mockReset();
    vi.mocked(request.post).mockReset();
  });

  it('list() GETs /finance/payables with status + supplierId filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([payable]);
    const res = await financePayableService.list({ status: 'OPEN', supplierId: 3 });
    expect(request.get).toHaveBeenCalledWith('/finance/payables', {
      params: { status: 'OPEN', supplierId: 3 },
    });
    expect(res).toHaveLength(1);
    expect(res[0].payableNo).toBe('AP-20261219-0001');
  });

  it('get() GETs /finance/payables/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(payable);
    const res = await financePayableService.get(1);
    expect(request.get).toHaveBeenCalledWith('/finance/payables/1');
    expect(res.id).toBe(1);
  });

  it('approve() POSTs /{id}/approve with no body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...payable, status: 'APPROVED' });
    const res = await financePayableService.approve(1);
    expect(request.post).toHaveBeenCalledWith('/finance/payables/1/approve', {});
    expect(res.status).toBe('APPROVED');
  });

  it('pay() POSTs /{id}/pay with no body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...payable, status: 'PAID' });
    const res = await financePayableService.pay(1);
    expect(request.post).toHaveBeenCalledWith('/finance/payables/1/pay', {});
    expect(res.status).toBe('PAID');
  });

  it('cancel() POSTs /{id}/cancel with reason in body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...payable, status: 'CANCELLED' });
    const res = await financePayableService.cancel(1, '采购单已取消');
    expect(request.post).toHaveBeenCalledWith('/finance/payables/1/cancel', {
      reason: '采购单已取消',
    });
    expect(res.status).toBe('CANCELLED');
  });

  it('4.46 reverse() POSTs /{id}/reverse with reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({
      id: 9, reversalNo: 'PRV-001', sourcePayableId: 1, direction: 'REVERSE',
      amount: 12500.5, currencyCode: 'CNY', reason: '重复付款', operatorId: 7,
      createdAt: '2026-12-19T10:00:00',
    });
    const res = await financePayableService.reverse(1, '重复付款');
    expect(request.post).toHaveBeenCalledWith('/finance/payables/1/reverse', { reason: '重复付款' });
    expect(res.direction).toBe('REVERSE');
  });

  it('4.46 redFlush() POSTs /{id}/red-flush with amount + reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({
      id: 10, reversalNo: 'PRV-002', sourcePayableId: 1, direction: 'RED',
      amount: 30, currencyCode: 'CNY', reason: '短款', operatorId: 7,
      createdAt: '2026-12-19T10:00:00',
    });
    const res = await financePayableService.redFlush(1, 30, '短款');
    expect(request.post).toHaveBeenCalledWith('/finance/payables/1/red-flush', {
      amount: 30, reason: '短款',
    });
    expect(res.direction).toBe('RED');
  });

  it('4.46 listReversals() GETs /{id}/reversals', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);
    await financePayableService.listReversals(1);
    expect(request.get).toHaveBeenCalledWith('/finance/payables/1/reversals');
  });
});
