/**
 * services/wms/stockCount.ts — smoke tests (Iteration 4.54).
 *
 * 锁盘点 10 端点：列表/详情/创建/开始/补行/录数/提交/调整/关闭/取消 + 权限常量。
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
import { stockCountService, STOCK_COUNT_PERMS } from '@/services/wms/stockCount';

describe('stockCountService', () => {
  it('exposes wms:count:* permission constants', () => {
    expect(STOCK_COUNT_PERMS).toEqual({
      list: 'wms:count:list',
      create: 'wms:count:create',
      update: 'wms:count:update',
      start: 'wms:count:start',
      submit: 'wms:count:submit',
      adjust: 'wms:count:adjust',
      close: 'wms:count:close',
      cancel: 'wms:count:cancel',
    });
  });

  it('list() GETs /wms/stock-counts with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { records: [], total: 0 } });
    await stockCountService.list({ pageNum: 1, pageSize: 20, warehouseId: 9, status: 'COUNTING' });

    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/wms/stock-counts');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      warehouseId: 9,
      status: 'COUNTING',
    });
  });

  it('get() GETs /wms/stock-counts/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.get(5);

    expect(request.get).toHaveBeenCalledWith('/wms/stock-counts/5');
  });

  it('create() POSTs body to /wms/stock-counts', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { warehouseId: 9, scopeLocationId: 31, scopeItemId: 41, remark: '月度盘点' };
    await stockCountService.create(body);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts', body);
  });

  it('start() POSTs an empty body to /{id}/start', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.start(5);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/start', {});
  });

  it('addLine() POSTs body to /{id}/lines', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { locationId: 31, itemId: 41, actualQty: 3, remark: '盘盈' };
    await stockCountService.addLine(5, body);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/lines', body);
  });

  it('updateLine() PUTs body to /{id}/lines/{lineId}', async () => {
    vi.mocked(request.put).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { actualQty: 48, remark: '复盘' };
    await stockCountService.updateLine(5, 88, body);

    expect(request.put).toHaveBeenCalledWith('/wms/stock-counts/5/lines/88', body);
  });

  it('submit() POSTs an empty body to /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.submit(5);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/submit', {});
  });

  it('adjust() POSTs an empty body to /{id}/adjust', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.adjust(5);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/adjust', {});
  });

  it('close() POSTs an empty body to /{id}/close', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.close(5);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/close', {});
  });

  it('cancel() POSTs an empty body to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await stockCountService.cancel(5);

    expect(request.post).toHaveBeenCalledWith('/wms/stock-counts/5/cancel', {});
  });
});
