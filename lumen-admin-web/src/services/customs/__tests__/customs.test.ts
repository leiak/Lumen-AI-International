/**
 * services/customs/customs.ts — HTTP surface lock (Iteration 4.23, T2).
 *
 * 报关 12 个端点。`GET /customs/declarations` 是本迭代新增的列表端点（T1 补口），
 * 此前只有按委托单查（`GET /customs/declarations/orders/{orderId}`）。
 *
 * 后端动作接参口径（`Map<String,Object>`）：`inspect` 取 `result`、
 * `reject`/`cancel`/`void`/`return` 取 `reason`；`pre-submit`/`submit`/`release`/`close` 无请求体。
 * 注意 `void` 是 JS 保留字，方法名用 `voided`，路径仍是 `/{id}/void`。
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
import { customsService } from '@/services/customs/customs';

describe('customsService', () => {
  it('list() GETs /customs/declarations with status + orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, declarationNo: 'DEC-1' }]);

    const rows = await customsService.list({ status: 'DECLARED', orderId: 7 });

    expect(request.get).toHaveBeenCalledWith('/customs/declarations', {
      params: { status: 'DECLARED', orderId: 7 },
    });
    expect(rows[0].declarationNo).toBe('DEC-1');
  });

  it('export() GETs /customs/declarations/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await customsService.export('pdf', { status: 'RELEASED', orderId: 7 });

    expect(request.get).toHaveBeenCalledWith('/customs/declarations/export', {
      params: { status: 'RELEASED', orderId: 7, format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank filters and defaults format to xlsx', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await customsService.export('xlsx', { status: '  ' });

    expect(request.get).toHaveBeenCalledWith('/customs/declarations/export', {
      params: { format: 'xlsx' },
      responseType: 'blob',
    });
  });

  it('list() drops blank status and undefined orderId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await customsService.list({ status: '  ' });

    expect(request.get).toHaveBeenCalledWith('/customs/declarations', { params: {} });
  });

  it('get() GETs /customs/declarations/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await customsService.get(3);

    expect(request.get).toHaveBeenCalledWith('/customs/declarations/3');
  });

  it('create() POSTs /customs/declarations with body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9 });
    const body = {
      orderId: 7,
      declarationType: 'EXPORT',
      currencyCode: 'CNY',
      totalDeclValue: 1000,
      items: [{ itemNo: 1, hsCode: '8471', cargoNameCn: '电脑', qty: 2, unit: '台' }],
    };

    await customsService.create(body);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations', body);
  });

  it('preSubmit() POSTs /{id}/pre-submit without body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.preSubmit(3);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/pre-submit');
  });

  it('submit() POSTs /{id}/submit without body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.submit(3);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/submit');
  });

  it('inspect() POSTs result', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.inspect(3, 'PASSED');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/inspect', {
      result: 'PASSED',
    });
  });

  it('release() POSTs /{id}/release without body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.release(3);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/release');
  });

  it('reject() POSTs reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.reject(3, 'HS 编码不符');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/reject', {
      reason: 'HS 编码不符',
    });
  });

  it('close() POSTs /{id}/close without body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.close(3);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/close');
  });

  it('cancel() POSTs reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.cancel(3, '客户撤单');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/cancel', {
      reason: '客户撤单',
    });
  });

  it('voided() POSTs /{id}/void with reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.voided(3, '重复建单');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/void', {
      reason: '重复建单',
    });
  });

  it('returnToDraft() POSTs /{id}/return with reason', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.returnToDraft(3, '资料不全');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/return', {
      reason: '资料不全',
    });
  });

  it('redraft() POSTs /{id}/redraft without body (4.41)', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.redraft(3);

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/redraft');
  });

  it('redraft() POSTs reason when provided (4.41)', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.redraft(3, '补充资料');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/redraft', {
      reason: '补充资料',
    });
  });

  it('inspectException() POSTs /{id}/inspect-exception with reason (4.41)', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 3 });

    await customsService.inspectException(3, '箱体破损');

    expect(request.post).toHaveBeenCalledWith('/customs/declarations/3/inspect-exception', {
      reason: '箱体破损',
    });
  });
});
