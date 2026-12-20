import { describe, it, expect, vi, beforeEach } from 'vitest';

import { http } from '../http';
import { supplierAuthService, supplierPortalService } from '../supplierService';

vi.mock('../http');

/** 4.48 供应商门户 service 单测：端点路径 + 身份隔离契约（不向后端传 supplierId）. */
describe('supplierService (4.48)', () => {
  beforeEach(() => { vi.clearAllMocks(); });

  it('login → POST /auth/supplier/login', async () => {
    const payload = { token: null, activeSupplierId: null, choices: [], userId: 1, username: 'u', realName: 'r' };
    (http.post as any).mockResolvedValue({ data: { code: 0, data: payload } });
    const res = await supplierAuthService.login({ username: 'u', password: 'p' });
    expect(http.post).toHaveBeenCalledWith('/auth/supplier/login', { username: 'u', password: 'p' });
    expect(res.userId).toBe(1);
  });

  it('selectSupplier → POST /auth/supplier/select-supplier', async () => {
    const payload = { token: 't', activeSupplierId: 7, choices: null, userId: 1, username: 'u', realName: 'r' };
    (http.post as any).mockResolvedValue({ data: { code: 0, data: payload } });
    const res = await supplierAuthService.selectSupplier(1, 7);
    expect(http.post).toHaveBeenCalledWith('/auth/supplier/select-supplier', { userId: 1, supplierId: 7 });
    expect(res.token).toBe('t');
  });

  it('listContracts → GET /supplier/contracts，只传 status，不传 supplierId', async () => {
    (http.get as any).mockResolvedValue({ data: { code: 0, data: [] } });
    await supplierPortalService.listContracts('ACTIVE');
    expect(http.get).toHaveBeenCalledWith('/supplier/contracts', { params: { status: 'ACTIVE' } });
    const call = (http.get as any).mock.calls[0][1] as { params: Record<string, unknown> };
    expect(call.params).not.toHaveProperty('supplierId');
  });

  it('listOrders → GET /supplier/orders，不传 supplierId', async () => {
    (http.get as any).mockResolvedValue({ data: { code: 0, data: [] } });
    await supplierPortalService.listOrders('CONFIRMED');
    expect(http.get).toHaveBeenCalledWith('/supplier/orders', { params: { status: 'CONFIRMED' } });
  });

  it('listPayables → GET /supplier/payables，不传 supplierId', async () => {
    (http.get as any).mockResolvedValue({ data: { code: 0, data: [] } });
    await supplierPortalService.listPayables('OPEN');
    expect(http.get).toHaveBeenCalledWith('/supplier/payables', { params: { status: 'OPEN' } });
  });
});
