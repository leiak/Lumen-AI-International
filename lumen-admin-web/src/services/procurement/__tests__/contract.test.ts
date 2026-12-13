/**
 * services/procurement/contract.ts — HTTP surface lock (Iteration 4.21, T1).
 *
 * 合同 4 个动作：list(supplierId?) / create / activate / expire / void。
 * `void` 在 JS 里是保留字，方法名用 `voidContract`，但路径仍是 `/void`。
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
import { purchaseContractService } from '@/services/procurement/contract';

describe('purchaseContractService', () => {
  it('list() GETs /procurement/contracts filtered by supplierId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 5, contractNo: 'PC-5' }]);

    const rows = await purchaseContractService.list(21);

    expect(request.get).toHaveBeenCalledWith('/procurement/contracts', { params: { supplierId: 21 } });
    expect(rows[0].contractNo).toBe('PC-5');
  });

  it('list() omits supplierId when not supplied', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await purchaseContractService.list();

    expect(request.get).toHaveBeenCalledWith('/procurement/contracts', { params: {} });
  });

  it('create() POSTs the contract payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 6, contractNo: 'PC-6' });
    const body = {
      supplierId: 21,
      contractAmount: 250000,
      currencyCode: 'CNY',
      validFrom: '2026-01-01',
      validTo: '2026-12-31',
      terms: '年度框架',
    };

    const created = await purchaseContractService.create(body);

    expect(request.post).toHaveBeenCalledWith('/procurement/contracts', body);
    expect(created.id).toBe(6);
  });

  it('get() GETs /procurement/contracts/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 6 });

    await purchaseContractService.get(6);

    expect(request.get).toHaveBeenCalledWith('/procurement/contracts/6');
  });

  it('activate() POSTs to /{id}/activate', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 6, status: 'ACTIVE' });

    const updated = await purchaseContractService.activate(6);

    expect(request.post).toHaveBeenCalledWith('/procurement/contracts/6/activate');
    expect(updated.status).toBe('ACTIVE');
  });

  it('expire() POSTs to /{id}/expire', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 6, status: 'EXPIRED' });

    await purchaseContractService.expire(6);

    expect(request.post).toHaveBeenCalledWith('/procurement/contracts/6/expire');
  });

  it('voidContract() POSTs to /{id}/void', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 6, status: 'VOID' });

    await purchaseContractService.voidContract(6);

    expect(request.post).toHaveBeenCalledWith('/procurement/contracts/6/void');
  });
});
