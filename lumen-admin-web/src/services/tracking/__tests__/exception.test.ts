/**
 * services/tracking/exception.ts — HTTP surface lock (Iteration 4.23, T2).
 *
 * 异常 9 个端点。`GET /exceptions` 是本迭代新增的列表端点（T1 补口）。
 *
 * 后端动作接参口径（`Map<String,Object>`）：`assign` 取 `assignee`、
 * `escalate`/`reopen` 取 `reason`、`ticket` 取 `ticketNo`、`resolve` 取 `solution`；
 * `close` 无请求体（`@RequestBody(required=false)`，可省）。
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
import { exceptionService } from '@/services/tracking/exception';

describe('exceptionService', () => {
  it('list() GETs /exceptions with status + severity', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, exceptionNo: 'EXC-1' }]);

    const rows = await exceptionService.list({ status: 'PENDING', severity: 'HIGH' });

    expect(request.get).toHaveBeenCalledWith('/exceptions', {
      params: { status: 'PENDING', severity: 'HIGH' },
    });
    expect(rows[0].exceptionNo).toBe('EXC-1');
  });

  it('list() drops blank filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await exceptionService.list({ status: ' ', severity: undefined });

    expect(request.get).toHaveBeenCalledWith('/exceptions', { params: {} });
  });

  it('export() GETs /exceptions/export as blob with filters + format', async () => {
    const blob = new Blob(['xlsx'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await exceptionService.export('xlsx', { status: 'PROCESSING', severity: 'HIGH' });

    expect(request.get).toHaveBeenCalledWith('/exceptions/export', {
      params: { status: 'PROCESSING', severity: 'HIGH', format: 'xlsx' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank filters and keeps format', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await exceptionService.export('pdf', { status: '  ' });

    expect(request.get).toHaveBeenCalledWith('/exceptions/export', {
      params: { format: 'pdf' },
      responseType: 'blob',
    });
  });

  it('get() GETs /exceptions/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 4 });

    await exceptionService.get(4);

    expect(request.get).toHaveBeenCalledWith('/exceptions/4');
  });

  it('create() POSTs /exceptions with body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 5 });
    const body = {
      orderId: 7,
      exceptionType: 'DELAY',
      severity: 'HIGH',
      description: '压港',
      occurredAt: '2026-12-14T09:00:00',
      responsibleParty: 'CARRIER',
    };

    await exceptionService.create(body);

    expect(request.post).toHaveBeenCalledWith('/exceptions', body);
  });

  it('assign() POSTs assignee', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.assign(4, 88);

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/assign', { assignee: 88 });
  });

  it('escalate() POSTs reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.escalate(4, '超时未响应');

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/escalate', { reason: '超时未响应' });
  });

  it('ticket() POSTs ticketNo', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.ticket(4, 'T-2026-001');

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/ticket', { ticketNo: 'T-2026-001' });
  });

  it('resolve() POSTs solution', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.resolve(4, '改配加班船');

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/resolve', { solution: '改配加班船' });
  });

  it('close() POSTs /exceptions/{id}/close without body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.close(4);

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/close');
  });

  it('reopen() POSTs reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 4 });

    await exceptionService.reopen(4, '客户异议');

    expect(request.post).toHaveBeenCalledWith('/exceptions/4/reopen', { reason: '客户异议' });
  });
});
