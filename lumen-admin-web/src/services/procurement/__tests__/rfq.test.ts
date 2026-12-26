/**
 * services/procurement/rfq — wire contract (Iteration 4.52).
 *
 * Locks the 13 endpoints of backend `RfqController`:
 *   GET  /procurement/rfqs?status=
 *   GET  /procurement/rfqs/{id}|/quotes|/compare
 *   POST /procurement/rfqs|/{id}/open|/quotes|/quotes/{quoteId}/withdraw
 *        |/{id}/close-round|/next-round|/award|/cancel|/convert-to-po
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
import { rfqService } from '@/services/procurement/rfq';

const rfq = {
  id: 500,
  rfqNo: 'RFQ-20261226-0001',
  title: '包装材料询价',
  prId: null,
  currencyCode: 'CNY',
  currentRound: 1,
  deadline: null,
  rfqStatus: 'DRAFT',
  awardedQuoteId: null,
  awardedSupplierId: null,
  awardedAmount: null,
  poId: null,
  cancelReason: null,
  remark: '备注',
  createdAt: '2026-12-26T09:00:00',
  items: [{ id: 1, sku: 'SKU-A', itemName: '物料A', qty: 10, uom: 'EA' }],
  supplierIds: [9],
};

const quote = {
  id: 900,
  rfqId: 500,
  roundNo: 1,
  supplierId: 9,
  totalAmount: 20,
  currencyCode: 'CNY',
  leadDays: 7,
  validUntil: '2027-01-31',
  quoteStatus: 'SUBMITTED',
  revision: 1,
  remark: '首轮',
  submittedAt: '2026-12-26T10:00:00',
  items: [{ id: 1, sku: 'SKU-A', itemName: '物料A', qty: 10, unitPrice: 2, amount: 20, uom: 'EA' }],
};

describe('rfqService', () => {
  beforeEach(() => {
    vi.mocked(request.get).mockReset();
    vi.mocked(request.post).mockReset();
  });

  it('list() GETs /procurement/rfqs with status filter', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([rfq]);
    const res = await rfqService.list({ status: 'OPEN' });
    expect(request.get).toHaveBeenCalledWith('/procurement/rfqs', { params: { status: 'OPEN' } });
    expect(res).toHaveLength(1);
    expect(res[0].rfqNo).toBe('RFQ-20261226-0001');
  });

  it('get() / quotes() / compare() GET detail endpoints', async () => {
    vi.mocked(request.get)
      .mockResolvedValueOnce(rfq)
      .mockResolvedValueOnce([quote])
      .mockResolvedValueOnce({ rfqId: 500, roundNo: 1, rows: [] });
    expect((await rfqService.get(500)).id).toBe(500);
    expect(await rfqService.quotes(500, { roundNo: 1, supplierId: 9 })).toHaveLength(1);
    expect(request.get).toHaveBeenCalledWith('/procurement/rfqs/500/quotes', {
      params: { roundNo: 1, supplierId: 9 },
    });
    const cmp = await rfqService.compare(500, 2);
    expect(request.get).toHaveBeenCalledWith('/procurement/rfqs/500/compare', {
      params: { roundNo: 2 },
    });
    expect(cmp.roundNo).toBe(1);
  });

  it('compare() without roundNo sends empty params', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ rfqId: 500, roundNo: 1, rows: [] });
    await rfqService.compare(500);
    expect(request.get).toHaveBeenCalledWith('/procurement/rfqs/500/compare', { params: {} });
  });

  it('create() POSTs /procurement/rfqs with items + supplierIds', async () => {
    const payload = {
      title: '包装材料询价',
      currencyCode: 'CNY',
      items: [{ sku: 'SKU-A', qty: 10, uom: 'EA' }],
      supplierIds: [9, 10],
    };
    vi.mocked(request.post).mockResolvedValueOnce(rfq);
    await rfqService.create(payload);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs', payload);
  });

  it('open() / closeRound() / nextRound() / convertToPo() POST state endpoints', async () => {
    vi.mocked(request.post)
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'OPEN' })
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'CLOSED' })
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'OPEN', currentRound: 2 })
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'AWARDED', poId: 700 });
    await rfqService.open(500);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/open', {});
    await rfqService.closeRound(500);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/close-round', {});
    await rfqService.nextRound(500);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/next-round', {});
    expect((await rfqService.convertToPo(500)).poId).toBe(700);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/convert-to-po', {});
  });

  it('submitQuote() POSTs /{id}/quotes with supplier + priced items', async () => {
    const payload = { supplierId: 9, leadDays: 7, items: [{ sku: 'SKU-A', unitPrice: 2 }] };
    vi.mocked(request.post).mockResolvedValueOnce(quote);
    await rfqService.submitQuote(500, payload);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/quotes', payload);
  });

  it('withdrawQuote() POSTs /{id}/quotes/{quoteId}/withdraw', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...quote, quoteStatus: 'WITHDRAWN' });
    await rfqService.withdrawQuote(500, 900);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/quotes/900/withdraw', {});
  });

  it('award() / cancel() POST quoteId / reason', async () => {
    vi.mocked(request.post)
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'AWARDED' })
      .mockResolvedValueOnce({ ...rfq, rfqStatus: 'CANCELLED' });
    await rfqService.award(500, 900);
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/award', { quoteId: 900 });
    await rfqService.cancel(500, '需求取消');
    expect(request.post).toHaveBeenCalledWith('/procurement/rfqs/500/cancel', { reason: '需求取消' });
  });
});
