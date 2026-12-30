/**
 * services/profit/profit.ts — smoke tests (Iteration 4.56).
 *
 * 锁利润核算 9 端点：成本行列表/录入、规则列表/新建/停用、快照列表/详情/创建/核算 + 权限常量。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';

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
import { profitService, PROFIT_PERMS } from '@/services/profit/profit';

describe('profitService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('exposes profit:* permission constants (9 keys)', () => {
    expect(PROFIT_PERMS).toEqual({
      costList: 'profit:cost:list',
      costCreate: 'profit:cost:create',
      ruleList: 'profit:rule:list',
      ruleCreate: 'profit:rule:create',
      ruleDisable: 'profit:rule:disable',
      snapshotList: 'profit:snapshot:list',
      snapshotView: 'profit:snapshot:view',
      snapshotCreate: 'profit:snapshot:create',
      snapshotCompute: 'profit:snapshot:compute',
    });
  });

  it('listCostItems() GETs /profit/cost-items with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [],
      total: 0,
      pageNum: 1,
      pageSize: 20,
    });
    const res = await profitService.listCostItems({
      pageNum: 1,
      pageSize: 20,
      orderId: 88,
      costType: 'FREIGHT',
    });
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/profit/cost-items');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      orderId: 88,
      costType: 'FREIGHT',
    });
    expect(res.total).toBe(0);
  });

  it('createCostItem() POSTs body to /profit/cost-items', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 1, costNo: 'CST20261230-0001' });
    const body = {
      orderId: 88,
      segmentId: 901,
      costType: 'FREIGHT',
      amount: 100,
      currencyCode: 'CNY',
      exchangeRate: 1,
    };
    const res = await profitService.createCostItem(body);
    expect(request.post).toHaveBeenCalledWith('/profit/cost-items', body);
    expect(res.costNo).toBe('CST20261230-0001');
  });

  it('listShareRules() GETs /profit/share-rules with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ records: [], total: 0 });
    await profitService.listShareRules({
      pageNum: 1,
      pageSize: 20,
      status: 'ACTIVE',
      partnerType: 'CARRIER',
      keyword: '承运',
    });
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/profit/share-rules');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      status: 'ACTIVE',
      partnerType: 'CARRIER',
      keyword: '承运',
    });
  });

  it('createShareRule() POSTs body to /profit/share-rules', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 2, status: 'ACTIVE' });
    const body = {
      ruleName: '销售提成',
      partnerType: 'SALES',
      partnerId: 77,
      shareRate: 0.1,
      remark: '季末复核',
    };
    const res = await profitService.createShareRule(body);
    expect(request.post).toHaveBeenCalledWith('/profit/share-rules', body);
    expect(res.id).toBe(2);
  });

  it('disableShareRule() POSTs to /profit/share-rules/{id}/disable', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 2, status: 'DISABLED' });
    const res = await profitService.disableShareRule(2);
    expect(request.post).toHaveBeenCalledWith('/profit/share-rules/2/disable', {});
    expect(res.status).toBe('DISABLED');
  });

  it('listSnapshots() GETs /profit/snapshots with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [{ id: 3, snapshotNo: 'PFT20261230-0001' }],
      total: 1,
    });
    const res = await profitService.listSnapshots({
      pageNum: 1,
      pageSize: 20,
      status: 'PENDING',
      orderId: 88,
      keyword: 'PFT',
    });
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/profit/snapshots');
    expect(opts?.params).toEqual({
      pageNum: 1,
      pageSize: 20,
      status: 'PENDING',
      orderId: 88,
      keyword: 'PFT',
    });
    expect(res.records[0].snapshotNo).toBe('PFT20261230-0001');
  });

  it('getSnapshot() GETs /profit/snapshots/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      id: 3,
      allocationItems: [{ id: 11, segmentId: 901 }],
      shareItems: [],
    });
    const res = await profitService.getSnapshot(3);
    expect(request.get).toHaveBeenCalledWith('/profit/snapshots/3');
    expect(res.allocationItems).toHaveLength(1);
  });

  it('createSnapshot() POSTs body to /profit/snapshots', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, status: 'PENDING' });
    const body = {
      orderId: 88,
      basis: 'CUSTOM',
      shares: [
        { segmentId: 901, weight: 3 },
        { segmentId: 902, weight: 1 },
      ],
      remark: '海运空运 3:1',
    };
    const res = await profitService.createSnapshot(body);
    expect(request.post).toHaveBeenCalledWith('/profit/snapshots', body);
    expect(res.status).toBe('PENDING');
  });

  it('computeSnapshot() POSTs to /profit/snapshots/{id}/compute', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3, status: 'COMPLETED' });
    const res = await profitService.computeSnapshot(3);
    expect(request.post).toHaveBeenCalledWith('/profit/snapshots/3/compute', {});
    expect(res.status).toBe('COMPLETED');
  });
});
