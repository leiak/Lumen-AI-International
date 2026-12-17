/**
 * services/handling/handling.ts — HTTP surface lock (Iteration 4.24, T2).
 *
 * 11 个管理端点。本迭代 T1 补 `GET /handling/tasks` 与 `GET /handling/orders`
 * （此前工单只有 POST + 3 个动作，无任何 GET）。
 * 动作接参：task advance 用 AdvanceRequest(action,reason,requestId)；
 * order exception 收 Map 取 `reason`；inspect 用 Map 取 `inspectedBy`。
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

describe('handlingService', () => {
  beforeEach(() => vi.clearAllMocks());

  it('listTasks() GETs /handling/tasks with status + orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, taskNo: 'TS-1' }]);

    const rows = await handlingService.listTasks({ status: 'LOADING', orderId: 7 });

    expect(request.get).toHaveBeenCalledWith('/handling/tasks', {
      params: { status: 'LOADING', orderId: 7 },
    });
    expect(rows[0].taskNo).toBe('TS-1');
  });

  it('listOrders() GETs /handling/orders with status + taskId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 2, handlingNo: 'HD-1' }]);

    const rows = await handlingService.listOrders({ status: 'SCHEDULED', taskId: 12 });

    expect(request.get).toHaveBeenCalledWith('/handling/orders', {
      params: { status: 'SCHEDULED', taskId: 12 },
    });
    expect(rows[0].handlingNo).toBe('HD-1');
  });

  it('exportTasks() GETs /handling/tasks/export as blob with filters + format', async () => {
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await handlingService.exportTasks('xlsx', { status: 'PENDING', orderId: 11 });

    expect(request.get).toHaveBeenCalledWith('/handling/tasks/export', {
      params: { status: 'PENDING', orderId: 11, format: 'xlsx' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('exportTasks() drops blank status and undefined orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await handlingService.exportTasks('pdf', { status: '' });

    expect(request.get).toHaveBeenCalledWith('/handling/tasks/export', {
      params: { format: 'pdf' },
      responseType: 'blob',
    });
  });

  it('list() drops blank filters', async () => {
    vi.mocked(request.get).mockResolvedValue([]);

    await handlingService.listTasks({ status: '  ' });
    await handlingService.listOrders({ taskId: undefined });

    expect(request.get).toHaveBeenNthCalledWith(1, '/handling/tasks', { params: {} });
    expect(request.get).toHaveBeenNthCalledWith(2, '/handling/orders', { params: {} });
  });

  it('task read/write endpoints', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });
    vi.mocked(request.post).mockResolvedValue({ id: 3 });
    const body = { action: 'arrive', reason: '到位', requestId: 'req-1' };

    await handlingService.getTask(3);
    await handlingService.createTask({ orderId: 7, tsMode: 'TRUCK' });
    await handlingService.advance(3, body);
    await handlingService.strategy(3);

    expect(request.get).toHaveBeenNthCalledWith(1, '/handling/tasks/3');
    expect(request.post).toHaveBeenNthCalledWith(1, '/handling/tasks', {
      orderId: 7,
      tsMode: 'TRUCK',
    });
    expect(request.post).toHaveBeenNthCalledWith(2, '/handling/tasks/3/advance', body);
    expect(request.get).toHaveBeenNthCalledWith(2, '/handling/tasks/3/strategy');
  });

  it('order action endpoints', async () => {
    vi.mocked(request.post).mockResolvedValue({ id: 5 });

    await handlingService.createOrder({ transshipmentTaskId: 3, workType: 'LOAD' });
    await handlingService.startOrder(5);
    await handlingService.completeOrder(5);
    await handlingService.exceptionOrder(5, '设备故障');

    expect(request.post).toHaveBeenNthCalledWith(1, '/handling/orders', {
      transshipmentTaskId: 3,
      workType: 'LOAD',
    });
    expect(request.post).toHaveBeenNthCalledWith(2, '/handling/orders/5/start');
    expect(request.post).toHaveBeenNthCalledWith(3, '/handling/orders/5/complete');
    expect(request.post).toHaveBeenNthCalledWith(4, '/handling/orders/5/exception', {
      reason: '设备故障',
    });
  });

  it('hubs() GETs /handling/hubs', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);
    await handlingService.hubs();
    expect(request.get).toHaveBeenCalledWith('/handling/hubs');
  });
});
