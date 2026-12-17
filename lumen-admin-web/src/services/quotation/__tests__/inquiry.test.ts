/**
 * services/quotation/inquiry.ts — HTTP surface lock (Iteration 4.22, T2).
 *
 * 锁住 8 个询价端点的 verb + path + body，页面重构不得静默改契约。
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
import { inquiryService } from '@/services/quotation/inquiry';

describe('inquiryService', () => {
  it('list() GETs /inquiries with status + customerId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, inquiryNo: 'INQ-1' }]);

    const rows = await inquiryService.list('PENDING_ASSIGN', 7);

    expect(request.get).toHaveBeenCalledWith('/inquiries', {
      params: { status: 'PENDING_ASSIGN', customerId: 7 },
    });
    expect(rows[0].inquiryNo).toBe('INQ-1');
  });

  it('list() drops blank status and undefined customerId', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([]);

    await inquiryService.list(undefined, undefined);

    expect(request.get).toHaveBeenCalledWith('/inquiries', { params: {} });
  });

  it('export() GETs /inquiries/export as blob with filters + format', async () => {
    const blob = new Blob(['pdf'], { type: 'application/pdf' });
    vi.mocked(request.get).mockResolvedValueOnce(blob);

    const out = await inquiryService.export('pdf', { status: 'PENDING_ASSIGN', customerId: 7 });

    expect(request.get).toHaveBeenCalledWith('/inquiries/export', {
      params: { status: 'PENDING_ASSIGN', customerId: 7, format: 'pdf' },
      responseType: 'blob',
    });
    expect(out).toBe(blob);
  });

  it('export() drops blank filters and keeps format', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(new Blob([]));

    await inquiryService.export('xlsx', { status: '  ' });

    expect(request.get).toHaveBeenCalledWith('/inquiries/export', {
      params: { format: 'xlsx' },
      responseType: 'blob',
    });
  });

  it('get() GETs /inquiries/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 3 });

    await inquiryService.get(3);

    expect(request.get).toHaveBeenCalledWith('/inquiries/3');
  });

  it('create() POSTs the payload and forwards cargo lines', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 9, inquiryNo: 'INQ-9' });
    const body = {
      type: 'FCL',
      customerId: 7,
      originPort: 'SHA',
      destPort: 'LAX',
      cargo: [{ cargoNameCn: '服装', pkgType: 'CTN', qty: 10, weightKg: 200 }],
    };

    const created = await inquiryService.create(body);

    expect(request.post).toHaveBeenCalledWith('/inquiries', body);
    expect(created.id).toBe(9);
  });

  it('assign() POSTs {salesId} to /{id}/assign', async () => {
    vi.mocked(request.post).mockResolvedValueOnce(null);

    await inquiryService.assign(3, 15);

    expect(request.post).toHaveBeenCalledWith('/inquiries/3/assign', { salesId: 15 });
  });

  it('accept() POSTs to /{id}/accept with no body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce(null);

    await inquiryService.accept(3);

    expect(request.post).toHaveBeenCalledWith('/inquiries/3/accept');
  });

  it('forward() POSTs to /{id}/forward with no body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce(null);

    await inquiryService.forward(3);

    expect(request.post).toHaveBeenCalledWith('/inquiries/3/forward');
  });

  it('withdraw() POSTs to /{id}/withdraw with no body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce(null);

    await inquiryService.withdraw(3);

    expect(request.post).toHaveBeenCalledWith('/inquiries/3/withdraw');
  });
});
