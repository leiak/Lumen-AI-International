/**
 * services/procurement/contractVersion — wire contract (Iteration 4.51).
 *
 * Locks the 10 endpoints of backend `ContractVersionController`:
 *   GET  /procurement/contract-versions?contractId=&status=
 *   GET  /procurement/contract-versions/{id}|/signatures|/digest
 *   POST /procurement/contract-versions/init|/{contractId}/amend|/{id}/submit|sign|activate|void
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('@/services/request', () => {
  const get = vi.fn();
  const post = vi.fn();
  const request = { get, post, put: vi.fn(), delete: vi.fn() };
  return {
    request,
    default: request,
    PageResult: class {},
    ApiEnvelope: class {},
    ApiError: class extends Error {},
  };
});

import { request } from '@/services/request';
import { contractVersionService } from '@/services/procurement/contractVersion';

const version = {
  id: 100,
  contractId: 10,
  versionNo: 1,
  contractAmount: 100,
  currencyCode: 'CNY',
  validFrom: '2026-01-01',
  validTo: '2026-12-31',
  terms: '条款A',
  changeReason: null,
  status: 'DRAFT',
  signingDigest: 'd'.repeat(64),
  signatureCount: 0,
  signedAt: null,
  activatedAt: null,
  createdAt: '2026-12-23T09:00:00',
};

describe('contractVersionService', () => {
  beforeEach(() => {
    vi.mocked(request.get).mockReset();
    vi.mocked(request.post).mockReset();
  });

  it('list() GETs /procurement/contract-versions with filters', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([version]);
    const res = await contractVersionService.list({ contractId: 10, status: 'ACTIVE' });
    expect(request.get).toHaveBeenCalledWith('/procurement/contract-versions', {
      params: { contractId: 10, status: 'ACTIVE' },
    });
    expect(res).toHaveLength(1);
    expect(res[0].versionNo).toBe(1);
  });

  it('get() / signatures() / digest() GET detail endpoints', async () => {
    vi.mocked(request.get).mockResolvedValueOnce(version).mockResolvedValueOnce([]).mockResolvedValueOnce({
      contractVersionId: 100, digest: 'd'.repeat(64),
    });
    expect((await contractVersionService.get(100)).id).toBe(100);
    await contractVersionService.signatures(100);
    expect(request.get).toHaveBeenCalledWith('/procurement/contract-versions/100/signatures');
    expect((await contractVersionService.digest(100)).digest).toBe('d'.repeat(64));
    expect(request.get).toHaveBeenCalledWith('/procurement/contract-versions/100/digest');
  });

  it('init() POSTs /init with contract payload', async () => {
    const payload = {
      supplierId: 9,
      contractAmount: 100,
      currencyCode: 'CNY',
      validFrom: '2026-01-01',
      validTo: '2026-12-31',
      terms: '条款A',
    };
    vi.mocked(request.post).mockResolvedValueOnce(version);
    await contractVersionService.init(payload);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/init', payload);
  });

  it('amend() POSTs /{contractId}/amend', async () => {
    const payload = {
      contractAmount: 120,
      currencyCode: 'CNY',
      validFrom: '2026-01-01',
      validTo: '2026-12-31',
      terms: '条款B',
      changeReason: '调价',
    };
    vi.mocked(request.post).mockResolvedValueOnce({ ...version, versionNo: 2 });
    await contractVersionService.amend(10, payload);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/10/amend', payload);
  });

  it('submit() POSTs /{id}/submit', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...version, status: 'SIGNING' });
    await contractVersionService.submit(100);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/100/submit', {});
  });

  it('sign() POSTs /{id}/sign with role/name/ref/expectedDigest', async () => {
    const payload = {
      signerRole: 'BUYER' as const,
      signerName: '采购甲',
      signatureRef: 'ESIGN-1',
      expectedDigest: 'd'.repeat(64),
    };
    vi.mocked(request.post).mockResolvedValueOnce({ ...version, status: 'SIGNING', signatureCount: 1 });
    await contractVersionService.sign(100, payload);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/100/sign', payload);
  });

  it('activate() / voidVersion() POST state endpoints', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ ...version, status: 'ACTIVE' });
    vi.mocked(request.post).mockResolvedValueOnce({ ...version, status: 'VOID' });
    await contractVersionService.activate(100);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/100/activate', {});
    await contractVersionService.voidVersion(100);
    expect(request.post).toHaveBeenCalledWith('/procurement/contract-versions/100/void', {});
  });
});
