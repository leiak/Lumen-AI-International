/**
 * services/handling/handling.ts — 枢纽/资源台端点锁 (Iteration 4.27, T1).
 *
 * 4 个新增方法（hubs() 4.24 已有）：availableHubs / availableResources /
 * occupyResource / releaseResource。仅锁 URL 与参数，不测后端语义。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const request = { get, post, put: vi.fn(), delete: vi.fn() };
  return { request, default: request, ApiError: class extends Error {} };
});

import { request } from '@/services/request';
import { handlingService } from '@/services/handling/handling';

describe('handlingService 枢纽/资源端点', () => {
  beforeEach(() => vi.clearAllMocks());

  it('availableHubs() GETs /handling/hubs/available', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, hubNo: 'HUB-1' }]);

    const rows = await handlingService.availableHubs();

    expect(request.get).toHaveBeenCalledWith('/handling/hubs/available');
    expect(rows[0].hubNo).toBe('HUB-1');
  });

  it('availableResources() GETs /handling/resources/available with hubId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 5, resourceNo: 'RES-5' }]);

    const rows = await handlingService.availableResources(12);

    expect(request.get).toHaveBeenCalledWith('/handling/resources/available', {
      params: { hubId: 12 },
    });
    expect(rows[0].resourceNo).toBe('RES-5');
  });

  it('availableResources() without hubId sends empty params', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await handlingService.availableResources();

    expect(request.get).toHaveBeenCalledWith('/handling/resources/available', {
      params: {},
    });
  });

  it('occupyResource() POSTs /handling/resources/occupy with payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 5, resStatus: 'OCCUPIED' });
    const payload = { resourceId: 5, occupiedBy: 'OP-9', requestId: 'req-1' };

    const row = await handlingService.occupyResource(payload);

    expect(request.post).toHaveBeenCalledWith('/handling/resources/occupy', payload);
    expect(row.resStatus).toBe('OCCUPIED');
  });

  it('releaseResource() POSTs /handling/resources/{id}/release with requestId', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 5, resStatus: 'IDLE' });

    const row = await handlingService.releaseResource(5, 'req-1');

    expect(request.post).toHaveBeenCalledWith('/handling/resources/5/release', {
      requestId: 'req-1',
    });
    expect(row.resStatus).toBe('IDLE');
  });

  it('releaseResource() without requestId sends empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 5, resStatus: 'IDLE' });

    await handlingService.releaseResource(5);

    expect(request.post).toHaveBeenCalledWith('/handling/resources/5/release', {});
  });

  // ---------------- 4.42 枢纽 / 资源 CRUD ----------------

  it('枢纽 CRUD 锁 URL 与请求体', async () => {
    vi.mocked(request.get).mockResolvedValue({ id: 21 });
    vi.mocked(request.post).mockResolvedValue({ id: 21 });
    vi.mocked(request.put).mockResolvedValue({ id: 21 });
    vi.mocked(request.delete).mockResolvedValue(undefined);
    const payload = { hubNo: 'HUB-NEW', hubName: '新枢纽' };

    await handlingService.getHub(21);
    await handlingService.createHub(payload);
    await handlingService.updateHub(21, payload);
    await handlingService.deleteHub(21);

    expect(request.get).toHaveBeenCalledWith('/handling/hubs/21');
    expect(request.post).toHaveBeenCalledWith('/handling/hubs', payload);
    expect(request.put).toHaveBeenCalledWith('/handling/hubs/21', payload);
    expect(request.delete).toHaveBeenCalledWith('/handling/hubs/21');
  });

  it('资源 CRUD 锁 URL 与请求体', async () => {
    vi.mocked(request.get).mockResolvedValue({ id: 5 });
    vi.mocked(request.post).mockResolvedValue({ id: 5 });
    vi.mocked(request.put).mockResolvedValue({ id: 5 });
    vi.mocked(request.delete).mockResolvedValue(undefined);
    const payload = { resourceNo: 'RES-NEW', resourceType: 'DOCK', transitHubId: 21 };

    await handlingService.getResource(5);
    await handlingService.createResource(payload);
    await handlingService.updateResource(5, payload);
    await handlingService.deleteResource(5);

    expect(request.get).toHaveBeenCalledWith('/handling/resources/5');
    expect(request.post).toHaveBeenCalledWith('/handling/resources', payload);
    expect(request.put).toHaveBeenCalledWith('/handling/resources/5', payload);
    expect(request.delete).toHaveBeenCalledWith('/handling/resources/5');
  });

  it('listResources() 全量列表按 hubId/status 过滤空值', async () => {
    vi.mocked(request.get).mockResolvedValue([{ id: 5, resStatus: 'OCCUPIED' }]);

    const rows = await handlingService.listResources({ hubId: 21, status: 'OCCUPIED' });
    expect(request.get).toHaveBeenCalledWith('/handling/resources', {
      params: { hubId: 21, status: 'OCCUPIED' },
    });
    expect(rows[0].resStatus).toBe('OCCUPIED');

    await handlingService.listResources();
    expect(request.get).toHaveBeenLastCalledWith('/handling/resources', { params: {} });
  });
});
