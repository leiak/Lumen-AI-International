/**
 * services/procurement/qualityClaim — wire contract (Iteration 4.50).
 *
 * Locks the 7 endpoints of backend `QualityClaimController`:
 *   GET  /procurement/quality-claims?status=&supplierId=
 *   GET  /procurement/quality-claims/{id}
 *   POST /procurement/quality-claims
 *   POST /procurement/quality-claims/{id}/submit|approve|reject|settle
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
import { qualityClaimService } from '@/services/procurement/qualityClaim';

const claim = {
  id: 1,
  claimNo: 'QCL-20261223-0001',
  poId: 7,
  supplierId: 3,
  payableId: 11,
  sku: 'SKU-1',
  itemName: '测试配件',
  qualityStatus: 'UNQUALIFIED',
  claimQty: 10,
  unitPrice: 10,
  penaltyRate: 0.8,
  claimAmount: 80,
  currencyCode: 'CNY',
  reason: '质检不合格',
  status: 'DRAFT',
  rejectReason: null,
  submittedAt: null,
  approvedAt: null,
  settledAt: null,
  createdAt: '2026-12-23T09:00:00',
};

describe('qualityClaimService', () => {
  beforeEach(() => {
    vi.mocked(request.get).mockReset();
    vi.mocked(request.post).mockReset();
  });

  it('list() GETs /procurement/quality-claims with status + supplierId filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([claim]);
    const res = await qualityClaimService.list({ status: 'APPROVED', supplierId: 3 });
    expect(request.get).toHaveBeenCalledWith('/procurement/quality-claims', {
      params: { status: 'APPROVED', supplierId: 3 },
    });
    expect(res).toHaveLength(1);
    expect(res[0].claimNo).toBe('QCL-20261223-0001');
  });

  it('get() GETs /procurement/quality-claims/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(claim);
    const res = await qualityClaimService.get(1);
    expect(request.get).toHaveBeenCalledWith('/procurement/quality-claims/1');
    expect(res.id).toBe(1);
  });

  it('create() POSTs poId/sku/penaltyRate/reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce(claim);
    const res = await qualityClaimService.create({
      poId: 7,
      sku: 'SKU-1',
      penaltyRate: 0.8,
      reason: '质检不合格',
    });
    expect(request.post).toHaveBeenCalledWith('/procurement/quality-claims', {
      poId: 7,
      sku: 'SKU-1',
      penaltyRate: 0.8,
      reason: '质检不合格',
    });
    expect(res.status).toBe('DRAFT');
  });

  it('submit() POSTs /{id}/submit with empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...claim, status: 'SUBMITTED' });
    const res = await qualityClaimService.submit(1);
    expect(request.post).toHaveBeenCalledWith('/procurement/quality-claims/1/submit', {});
    expect(res.status).toBe('SUBMITTED');
  });

  it('approve() POSTs /{id}/approve with empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...claim, status: 'APPROVED' });
    const res = await qualityClaimService.approve(1);
    expect(request.post).toHaveBeenCalledWith('/procurement/quality-claims/1/approve', {});
    expect(res.status).toBe('APPROVED');
  });

  it('reject() POSTs /{id}/reject with reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...claim, status: 'REJECTED', rejectReason: '差异已修复' });
    const res = await qualityClaimService.reject(1, '差异已修复');
    expect(request.post).toHaveBeenCalledWith('/procurement/quality-claims/1/reject', {
      reason: '差异已修复',
    });
    expect(res.status).toBe('REJECTED');
  });

  it('settle() POSTs /{id}/settle with empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...claim, status: 'SETTLED' });
    const res = await qualityClaimService.settle(1);
    expect(request.post).toHaveBeenCalledWith('/procurement/quality-claims/1/settle', {});
    expect(res.status).toBe('SETTLED');
  });
});
