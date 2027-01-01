/**
 * 4.60 — portalQuotationService 端点与响应解包单测（客户侧询价/报价）.
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import {
  portalQuotationService,
  INQUIRY_STATUS_LABEL,
  QUOTATION_STATUS_LABEL,
} from '../portalQuotationService';

describe('portalQuotationService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('listInquiries() GETs /customer/inquiries and passes optional status', async () => {
    const rows = [{ id: 1, inquiryNo: 'INQ-1', inquiryStatus: 'QUOTED' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalQuotationService.listInquiries();
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/inquiries');
    expect((http.get as any).mock.calls[0][1]).toEqual({ params: {} });
    expect(result).toEqual(rows);

    await portalQuotationService.listInquiries('QUOTED');
    expect((http.get as any).mock.calls[1][1]).toEqual({ params: { status: 'QUOTED' } });
  });

  it('getInquiry() GETs /customer/inquiries/{id}', async () => {
    const row = { id: 7, inquiryNo: 'INQ-7', inquiryStatus: 'QUOTED' };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalQuotationService.getInquiry(7);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/inquiries/7');
    expect(result).toEqual(row);
  });

  it('listQuotations() GETs /customer/quotations and passes optional status', async () => {
    const rows = [{ id: 5, quotationNo: 'QT-5', quotationStatus: 'SENT' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    await portalQuotationService.listQuotations();
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/quotations');
    expect((http.get as any).mock.calls[0][1]).toEqual({ params: {} });

    await portalQuotationService.listQuotations('SENT');
    expect((http.get as any).mock.calls[1][1]).toEqual({ params: { status: 'SENT' } });
  });

  it('getQuotation() GETs /customer/quotations/{id}', async () => {
    const row = { id: 5, quotationNo: 'QT-5', quotationStatus: 'SENT', items: [] };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalQuotationService.getQuotation(5);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/quotations/5');
    expect(result).toEqual(row);
  });

  it('markViewed/accept/reject POST the matching paths and payload', async () => {
    (http.post as any).mockResolvedValue({ data: { code: 0, data: {} } });

    await portalQuotationService.markViewed(5);
    expect((http.post as any).mock.calls[0][0]).toBe('/customer/quotations/5/view');
    await portalQuotationService.accept(5);
    expect((http.post as any).mock.calls[1][0]).toBe('/customer/quotations/5/accept');
    await portalQuotationService.reject(5, '价格过高');
    expect((http.post as any).mock.calls[2][0]).toBe('/customer/quotations/5/reject');
    expect((http.post as any).mock.calls[2][1]).toEqual({ reason: '价格过高' });
  });

  it('exposes zh labels for inquiry/quotation statuses', () => {
    expect(INQUIRY_STATUS_LABEL.QUOTED).toBe('已报价');
    expect(QUOTATION_STATUS_LABEL.SENT).toBe('已发送');
    expect(QUOTATION_STATUS_LABEL.ACCEPTED).toBe('已接受');
  });
});
