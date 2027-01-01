/**
 * services/quotation/quotation.ts — HTTP surface lock (Iteration 4.22, T2).
 *
 * 报价有「状态轨 + 审批轨」双字段，但端点只按 quotationStatus 走，这里逐条钉住。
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
import { quotationService } from '@/services/quotation/quotation';

describe('quotationService', () => {
  it('list() GETs /quotations with status + customerId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, quotationNo: 'QT-1' }]);

    const rows = await quotationService.list('DRAFT', 7);

    expect(request.get).toHaveBeenCalledWith('/quotations', {
      params: { status: 'DRAFT', customerId: 7 },
    });
    expect(rows[0].quotationNo).toBe('QT-1');
  });

  it('export() GETs /quotations/export as blob with filters + format', async () => {
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await quotationService.export('xlsx', { status: 'SENT', customerId: 7 });

    expect(request.get).toHaveBeenCalledWith('/quotations/export', {
      params: { status: 'SENT', customerId: 7, format: 'xlsx' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank filters and keeps format', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await quotationService.export('pdf', { status: '  ' });

    expect(request.get).toHaveBeenCalledWith('/quotations/export', {
      params: { format: 'pdf' },
      responseType: 'blob',
    });
  });

  it('get() GETs /quotations/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await quotationService.get(3);

    expect(request.get).toHaveBeenCalledWith('/quotations/3');
  });

  it('createDraft() POSTs the draft payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9, quotationNo: 'QT-9' });
    const body = { inquiryId: 5, title: '上海-洛杉矶 40HC', currencyCode: 'USD', validDays: 7 };

    const created = await quotationService.createDraft(body);

    expect(request.post).toHaveBeenCalledWith('/quotations', body);
    expect(created.quotationNo).toBe('QT-9');
  });

  it('submit() POSTs to /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, quotationStatus: 'PENDING_APPROVAL' });

    const v = await quotationService.submit(3);

    expect(request.post).toHaveBeenCalledWith('/quotations/3/submit');
    expect(v.quotationStatus).toBe('PENDING_APPROVAL');
  });

  it('approve() POSTs to /{id}/approve', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await quotationService.approve(3);

    expect(request.post).toHaveBeenCalledWith('/quotations/3/approve');
  });

  it('reject() POSTs {reason} to /{id}/reject', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await quotationService.reject(3, '毛利率过低');

    expect(request.post).toHaveBeenCalledWith('/quotations/3/reject', { reason: '毛利率过低' });
  });

  it('send() POSTs to /{id}/send (锁价锁汇率)', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, priceLockedAt: '2026-12-13T10:00:00' });

    const v = await quotationService.send(3);

    expect(request.post).toHaveBeenCalledWith('/quotations/3/send');
    expect(v.priceLockedAt).toBe('2026-12-13T10:00:00');
  });

  it('withdraw() POSTs to /{id}/withdraw', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await quotationService.withdraw(3);

    expect(request.post).toHaveBeenCalledWith('/quotations/3/withdraw');
  });

  it('4.62 compute() POSTs /quotations/compute with currency, discount and fee rules', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({
      lines: [],
      subtotalAmount: 200,
      discountAmount: 20,
      totalAmount: 180,
      costTotal: 150,
      grossProfit: 30,
      grossMarginPct: 0.1667,
      rateSource: 'PUBLIC',
      needsApproval: false,
    });
    const payload = {
      inquiryId: 5,
      currencyCode: 'USD',
      discountAmount: 20,
      feeRules: [
        {
          feeType: 'OCEAN_FREIGHT',
          feeName: '海运费',
          feeCategory: 'BASE',
          calcBasis: 'TICKET',
          unitPrice: 200,
          costUnitPrice: 150,
          currencyCode: 'USD',
          rateSource: 'PUBLIC',
        },
      ],
    };

    const out = await quotationService.compute(payload);

    expect(request.post).toHaveBeenCalledWith('/quotations/compute', payload);
    expect(out.totalAmount).toBe(180);
    expect(out.needsApproval).toBe(false);
  });

  it('4.62 updateItems() PUTs /quotations/{id}/items with items + discount', async () => {
    vi.mocked(request.put).mockResolvedValueOnce({ id: 8, quotationNo: 'QT-8', totalAmount: 270 });
    const payload = {
      discountAmount: 30,
      items: [
        {
          feeType: 'OCEAN_FREIGHT',
          feeName: '海运费',
          feeCategory: 'BASE',
          calcBasis: 'TICKET',
          qty: 1,
          unitPrice: 200,
          costAmount: 150,
          currencyCode: 'USD',
        },
      ],
    };

    const out = await quotationService.updateItems(8, payload);

    expect(request.put).toHaveBeenCalledWith('/quotations/8/items', payload);
    expect(out.totalAmount).toBe(270);
  });
});
