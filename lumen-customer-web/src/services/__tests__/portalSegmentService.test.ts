/**
 * 4.25-T1 — portalSegmentService 端点与响应解包单测（客户只读侧）。
 * 用 http.mock + calls[calls.length-1]（本仓 target ES2020，不用 Array.at）。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import { portalSegmentService } from '../portalSegmentService';

describe('portalSegmentService', () => {
  beforeEach(() => { vi.clearAllMocks(); });

  it('byOrder() GETs /customer/segments/orders/{orderId} and unwraps data', async () => {
    const rows = [{ id: 1, segmentNoLabel: 'SEG-1', segmentStatus: 'PICKED' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalSegmentService.byOrder(7);

    expect(http.get).toHaveBeenCalledTimes(1);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/segments/orders/7');
    expect(result).toEqual(rows);
  });

  it('detail() GETs /customer/segments/{id} and unwraps data (4.40)', async () => {
    const row = { id: 11, segmentNoLabel: 'SEG-1', segmentStatus: 'PICKED' };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalSegmentService.detail(11);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/segments/11');
    expect(result).toEqual(row);
  });

  it('overall() GETs the derived overall endpoint', async () => {
    const overall = { orderId: 7, overallStatus: 'PARTIAL', totalSegments: 2 };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: overall } });

    const result = await portalSegmentService.overall(7);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/segments/orders/7/overall');
    expect(result).toEqual(overall);
  });
});
