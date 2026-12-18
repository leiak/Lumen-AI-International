/**
 * 4.25-T1 — portalReverseService 三个只读端点单测。
 * 客户侧没有 POST：这里只验证 GET 路径与响应解包。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import { portalReverseService } from '../portalReverseService';

describe('portalReverseService', () => {
  beforeEach(() => { vi.clearAllMocks(); });

  it('myRequests() GETs /customer/reverse/requests', async () => {
    const rows = [{ id: 5, returnNo: 'RTN-1', requestStatus: 'APPROVED' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalReverseService.myRequests();

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/reverse/requests');
    expect(result).toEqual(rows);
  });

  it('myRequest() GETs /customer/reverse/requests/{id}', async () => {
    const row = { id: 5, returnNo: 'RTN-1' };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalReverseService.myRequest(5);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/reverse/requests/5');
    expect(result).toEqual(row);
  });

  it('myOrder() GETs /customer/reverse/orders/{id}', async () => {
    const row = { id: 8, returnOrderNo: 'RTO-1', items: [] };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalReverseService.myOrder(8);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/reverse/orders/8');
    expect(result).toEqual(row);
  });

  it('myInspections() GETs /customer/reverse/orders/{id}/inspections (4.40)', async () => {
    const rows = [{ id: 3, returnOrderId: 8, result: 'PASS', disposition: 'RESTOCKED' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalReverseService.myInspections(8);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/reverse/orders/8/inspections');
    expect(result).toEqual(rows);
  });
});
