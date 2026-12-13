/**
 * services/procurement/supplier.ts — HTTP surface lock (Iteration 4.21, T1).
 *
 * 目的：把供应商端点钉在 (verb + path + params/body) 上，页面重构不得静默改契约。
 * Mock 写法照 `src/services/wms/__tests__/inbound.test.ts`：直接 mock 共享的
 * `request` axios 实例，service 模块只做转发。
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
import { purchaseSupplierService } from '@/services/procurement/supplier';

describe('purchaseSupplierService', () => {
  it('list() GETs /procurement/suppliers with the status filter', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, supplierNo: 'SUP-1', status: 'ACTIVE' }]);

    const rows = await purchaseSupplierService.list('ACTIVE');

    expect(request.get).toHaveBeenCalledWith('/procurement/suppliers', { params: { status: 'ACTIVE' } });
    expect(rows).toHaveLength(1);
    expect(rows[0].supplierNo).toBe('SUP-1');
  });

  it('list() omits the status param when not supplied', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await purchaseSupplierService.list();

    expect(request.get).toHaveBeenCalledWith('/procurement/suppliers', { params: {} });
  });

  it('create() POSTs the create payload to /procurement/suppliers', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9, supplierNo: 'SUP-9' });
    const body = {
      code: 'SUP-EXT-1',
      name: '宁波远洋供应链',
      contactName: '王工',
      contactPhone: '13800000000',
      email: 'wang@example.com',
      category: 'FREIGHT',
      paymentTerms: 'NET30',
      remark: '测试供应商',
    };

    const created = await purchaseSupplierService.create(body);

    expect(request.post).toHaveBeenCalledWith('/procurement/suppliers', body);
    expect(created.id).toBe(9);
  });

  it('get() GETs /procurement/suppliers/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await purchaseSupplierService.get(3);

    expect(request.get).toHaveBeenCalledWith('/procurement/suppliers/3');
  });

  it('changeStatus() POSTs {status} to /{id}/status', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, status: 'INACTIVE' });

    const updated = await purchaseSupplierService.changeStatus(3, 'INACTIVE');

    expect(request.post).toHaveBeenCalledWith('/procurement/suppliers/3/status', { status: 'INACTIVE' });
    expect(updated.status).toBe('INACTIVE');
  });
});
