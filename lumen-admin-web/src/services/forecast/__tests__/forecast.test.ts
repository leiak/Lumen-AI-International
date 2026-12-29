/**
 * services/forecast/forecast.ts — smoke tests (Iteration 4.55).
 *
 * 锁预测批次 5 端点：列表 / 详情 / 创建 / 执行 / 校准 + 权限常量。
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
import { forecastRunService, FORECAST_PERMS } from '@/services/forecast/forecast';

describe('forecastRunService', () => {
  it('exposes forecast:run:* permission constants', () => {
    expect(FORECAST_PERMS).toEqual({
      list: 'forecast:run:list',
      view: 'forecast:run:view',
      create: 'forecast:run:create',
      execute: 'forecast:run:execute',
      recalibrate: 'forecast:run:recalibrate',
    });
  });

  it('list() GETs /forecast/runs with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      code: 0,
      data: { records: [], total: 0 },
    });
    await forecastRunService.list({
      pageNum: 1,
      pageSize: 20,
      status: 'COMPLETED',
      dimensionType: 'GLOBAL',
      keyword: 'FC',
    });

    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/forecast/runs');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      status: 'COMPLETED',
      dimensionType: 'GLOBAL',
      keyword: 'FC',
    });
  });

  it('get() GETs /forecast/runs/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ code: 0, data: { id: 7 } });
    await forecastRunService.get(7);

    expect(request.get).toHaveBeenCalledWith('/forecast/runs/7');
  });

  it('create() POSTs body to /forecast/runs', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 7 } });
    const body = {
      dimensionType: 'GLOBAL',
      granularity: 'MONTH',
      lookbackPeriods: 3,
      horizonPeriods: 2,
      confidencePct: 90,
    };
    await forecastRunService.create(body);

    expect(request.post).toHaveBeenCalledWith('/forecast/runs', body);
  });

  it('execute() POSTs to /forecast/runs/{id}/execute', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 7 } });
    await forecastRunService.execute(7);

    expect(request.post).toHaveBeenCalledWith('/forecast/runs/7/execute', {});
  });

  it('recalibrate() POSTs to /forecast/runs/{id}/recalibrate', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ code: 0, data: { id: 7 } });
    await forecastRunService.recalibrate(7);

    expect(request.post).toHaveBeenCalledWith('/forecast/runs/7/recalibrate', {});
  });

  it('list() returns the paged payload (envelope already unwrapped by interceptor)', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [
        {
          id: 7,
          runNo: 'FC20261229-0001',
          dimensionType: 'GLOBAL',
          granularity: 'MONTH',
          status: 'PENDING',
        },
      ],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    const res = await forecastRunService.list();
    expect(res.total).toBe(1);
    expect(res.pageNum).toBe(1);
    expect(res.records[0].runNo).toBe('FC20261229-0001');
  });
});
