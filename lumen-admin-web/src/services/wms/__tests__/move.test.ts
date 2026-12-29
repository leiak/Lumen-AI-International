/**
 * services/wms/move.ts — smoke tests (Iteration 4.54).
 *
 * 锁移库 7 端点：列表/详情/创建/更新/删除/执行/取消 + 权限常量。
 */

import { describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const put = vi.fn();
  const del = vi.fn();
  const request = { get, post, put, delete: del };
  return {
    request,
    default: request,
    PageResult: class {},
    R: class {},
    ApiError: class extends Error {},
  };
});

import { request } from '@/services/request';
import { moveOrderService, MOVE_PERMS } from '@/services/wms/move';

const lines = [
  { itemId: 1, fromLocationId: 2, toLocationId: 3, qty: 30 },
];

describe('moveOrderService', () => {
  it('exposes wms:move:* permission constants', () => {
    expect(MOVE_PERMS).toEqual({
      list: 'wms:move:list',
      create: 'wms:move:create',
      update: 'wms:move:update',
      execute: 'wms:move:execute',
      cancel: 'wms:move:cancel',
    });
  });

  it('list() GETs /wms/move-orders with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { records: [], total: 0 } });
    await moveOrderService.list({ pageNum: 1, pageSize: 20, warehouseId: 9, status: 'DRAFT' });

    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/wms/move-orders');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      warehouseId: 9,
      status: 'DRAFT',
    });
  });

  it('get() GETs /wms/move-orders/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await moveOrderService.get(5);

    expect(request.get).toHaveBeenCalledWith('/wms/move-orders/5');
  });

  it('create() POSTs body to /wms/move-orders', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { warehouseId: 9, reason: '库内移位', remark: 'r', lines };
    await moveOrderService.create(body);

    expect(request.post).toHaveBeenCalledWith('/wms/move-orders', body);
  });

  it('update() PUTs body to /wms/move-orders/{id}', async () => {
    vi.mocked(request.put).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { reason: '改原因', lines };
    await moveOrderService.update(5, body);

    expect(request.put).toHaveBeenCalledWith('/wms/move-orders/5', body);
  });

  it('remove() DELETEs /wms/move-orders/{id}', async () => {
    vi.mocked(request.delete).mockResolvedValueOnce({ code: 0, data: null });
    await moveOrderService.remove(5);

    expect(request.delete).toHaveBeenCalledWith('/wms/move-orders/5');
  });

  it('execute() POSTs an empty body to /{id}/execute', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await moveOrderService.execute(5);

    expect(request.post).toHaveBeenCalledWith('/wms/move-orders/5/execute', {});
  });

  it('cancel() POSTs an empty body to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await moveOrderService.cancel(5);

    expect(request.post).toHaveBeenCalledWith('/wms/move-orders/5/cancel', {});
  });
});
