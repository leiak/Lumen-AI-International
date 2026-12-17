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
});
