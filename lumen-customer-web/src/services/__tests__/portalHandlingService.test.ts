/**
 * 4.25-T1 — portalHandlingService 端点与响应解包单测（客户只读侧）。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import { portalHandlingService } from '../portalHandlingService';

describe('portalHandlingService', () => {
  beforeEach(() => { vi.clearAllMocks(); });

  it('byOrder() GETs /customer/handling/orders/{orderId} and unwraps data', async () => {
    const rows = [{ id: 3, taskNo: 'TS-1', tsStatus: 'LOADING' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalHandlingService.byOrder(7);

    expect(http.get).toHaveBeenCalledTimes(1);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/handling/orders/7');
    expect(result).toEqual(rows);
  });

  it('task() GETs /customer/handling/tasks/{id} and unwraps data (4.40)', async () => {
    const row = { id: 21, taskNo: 'TSK-1', tsStatus: 'LOADING' };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalHandlingService.task(21);

    expect((http.get as any).mock.calls[0][0]).toBe('/customer/handling/tasks/21');
    expect(result).toEqual(row);
  });
});
