/**
 * services/wms/wave.ts — smoke tests (Iteration 4.54).
 *
 * 锁波次 5 端点：列表/详情/创建/任务拣货/取消 + 权限常量。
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
import { pickWaveService, WAVE_PERMS } from '@/services/wms/wave';

describe('pickWaveService', () => {
  it('exposes wms:wave:* permission constants', () => {
    expect(WAVE_PERMS).toEqual({
      list: 'wms:wave:list',
      create: 'wms:wave:create',
      pick: 'wms:wave:pick',
      cancel: 'wms:wave:cancel',
    });
  });

  it('list() GETs /wms/pick-waves with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { records: [], total: 0 } });
    await pickWaveService.list({ pageNum: 1, pageSize: 20, warehouseId: 9, status: 'PENDING' });

    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/wms/pick-waves');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      warehouseId: 9,
      status: 'PENDING',
    });
  });

  it('get() GETs /wms/pick-waves/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await pickWaveService.get(5);

    expect(request.get).toHaveBeenCalledWith('/wms/pick-waves/5');
  });

  it('create() POSTs body to /wms/pick-waves', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    const body = { warehouseId: 9, noteIds: [11, 12], remark: '早班波次' };
    await pickWaveService.create(body);

    expect(request.post).toHaveBeenCalledWith('/wms/pick-waves', body);
  });

  it('pickTask() POSTs qty to /{waveId}/tasks/{taskId}/pick', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await pickWaveService.pickTask(5, 77, { qty: 4 });

    expect(request.post).toHaveBeenCalledWith('/wms/pick-waves/5/tasks/77/pick', { qty: 4 });
  });

  it('cancel() POSTs an empty body to /{id}/cancel', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 5 } });
    await pickWaveService.cancel(5);

    expect(request.post).toHaveBeenCalledWith('/wms/pick-waves/5/cancel', {});
  });
});
