/**
 * services/booking/document.ts — HTTP surface lock (Iteration 4.59).
 *
 * 锁 BL / SI / Container 三个 service 的路径、入参与状态常量（4.59 新增 3 个按订舱列表端点）。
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
import {
  BL_STATUS_LABEL,
  CONTAINER_NEXT_ACTION,
  CONTAINER_STATUS_LABEL,
  SI_STATUS_LABEL,
  blService,
  containerService,
  siService,
} from '@/services/booking/document';

describe('booking document service', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('exposes status labels and container next-action map', () => {
    expect(Object.keys(BL_STATUS_LABEL)).toEqual([
      'DRAFT',
      'PENDING_CONFIRM',
      'CONFIRMED',
      'AMENDED',
      'ISSUED',
      'RELEASED',
      'TELEX_RELEASE',
      'VOIDED',
    ]);
    expect(Object.keys(SI_STATUS_LABEL)).toEqual([
      'DRAFT',
      'SUBMITTED',
      'CONFIRMED',
      'REJECTED',
      'COMPLETED',
    ]);
    expect(Object.keys(CONTAINER_STATUS_LABEL)).toHaveLength(11);
    expect(CONTAINER_NEXT_ACTION.PRE_PICKUP).toEqual({ action: 'pick', label: '提取空柜' });
    expect(CONTAINER_NEXT_ACTION.DISPATCHED).toEqual({ action: 'sign', label: '签收' });
    expect(CONTAINER_NEXT_ACTION.EXCEPTION).toBeUndefined();
  });

  it('blService.listByBooking GETs /bookings/{id}/bls', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, blNo: 'BL-1', blStatus: 'DRAFT' }]);

    const rows = await blService.listByBooking(6);

    expect(request.get).toHaveBeenCalledWith('/bookings/6/bls');
    expect(rows[0].blNo).toBe('BL-1');
  });

  it('blService.create POSTs /bookings/{id}/bl with payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 2, blNo: 'BL-2', blStatus: 'DRAFT' });
    const payload = {
      blType: 'ORIGINAL',
      releaseType: 'ORIGINAL',
      freightTerm: 'PREPAID',
      originalCopies: 3,
      cargo: [{ marks: 'M', cargoDesc: '服装', pkgs: 10, pkgType: 'CTN' }],
    };

    await blService.create(6, payload);

    expect(request.post).toHaveBeenCalledWith('/bookings/6/bl', payload);
  });

  it('blService actions POST the right paths and bodies', async () => {
    vi.mocked(request.post).mockResolvedValue({ id: 1, blNo: 'BL-1', blStatus: 'DRAFT' });

    await blService.submit(1);
    await blService.confirm(1);
    await blService.returnDraft(1, '货描有误');
    await blService.amend(1, '改收货人', 50);
    await blService.amend(1, '改收货人');
    await blService.issue(1, '2026-12-31');
    await blService.release(1, 'shipper');
    await blService.telexRelease(1, 99);
    await blService.telexRelease(1);
    await blService.voidBl(1, '重复');

    expect(request.post).toHaveBeenNthCalledWith(1, '/bl/1/submit');
    expect(request.post).toHaveBeenNthCalledWith(2, '/bl/1/confirm');
    expect(request.post).toHaveBeenNthCalledWith(3, '/bl/1/return', { reason: '货描有误' });
    expect(request.post).toHaveBeenNthCalledWith(4, '/bl/1/amend', { reason: '改收货人', fee: 50 });
    expect(request.post).toHaveBeenNthCalledWith(5, '/bl/1/amend', { reason: '改收货人' });
    expect(request.post).toHaveBeenNthCalledWith(6, '/bl/1/issue', { issueDate: '2026-12-31' });
    expect(request.post).toHaveBeenNthCalledWith(7, '/bl/1/release', { releasedTo: 'shipper' });
    expect(request.post).toHaveBeenNthCalledWith(8, '/bl/1/telex-release', { authorizedBy: 99 });
    expect(request.post).toHaveBeenNthCalledWith(9, '/bl/1/telex-release', {});
    expect(request.post).toHaveBeenNthCalledWith(10, '/bl/1/void', { reason: '重复' });
  });

  it('siService covers list/create/actions', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 3, siNo: 'SI-1', siStatus: 'DRAFT' }]);
    vi.mocked(request.post).mockResolvedValue({ id: 3, siNo: 'SI-1', siStatus: 'DRAFT' });

    const rows = await siService.listByBooking(6);
    await siService.create(6, { vgmWeightKg: 20000, vgmMethod: 'WEIGH', vgmCertNo: 'VGM-1' });
    await siService.submit(3);
    await siService.confirm(3);
    await siService.reject(3, '重量不符');
    await siService.complete(3);

    expect(rows[0].siNo).toBe('SI-1');
    expect(request.get).toHaveBeenCalledWith('/bookings/6/sis');
    expect(request.post).toHaveBeenNthCalledWith(1, '/bookings/6/si', {
      vgmWeightKg: 20000,
      vgmMethod: 'WEIGH',
      vgmCertNo: 'VGM-1',
    });
    expect(request.post).toHaveBeenNthCalledWith(2, '/si/3/submit');
    expect(request.post).toHaveBeenNthCalledWith(3, '/si/3/confirm');
    expect(request.post).toHaveBeenNthCalledWith(4, '/si/3/reject', { reason: '重量不符' });
    expect(request.post).toHaveBeenNthCalledWith(5, '/si/3/complete');
  });

  it('containerService covers list/create/transition', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([
      { id: 4, containerNo: 'MSKU1234567', currentStatus: 'PRE_PICKUP' },
    ]);
    vi.mocked(request.post).mockResolvedValue({
      id: 4,
      containerNo: 'MSKU1234567',
      currentStatus: 'PRE_PICKUP',
    });

    const rows = await containerService.listByBooking(6);
    await containerService.create(6, {
      containerNo: 'MSKU1234567',
      blId: 2,
      containerTypeCode: '40HC',
      sealNo: 'S1',
    });
    await containerService.transition(4, 'pick');
    await containerService.transition(4, 'exception', '柜损');

    expect(rows[0].containerNo).toBe('MSKU1234567');
    expect(request.get).toHaveBeenCalledWith('/bookings/6/containers');
    expect(request.post).toHaveBeenNthCalledWith(1, '/bookings/6/containers', {
      containerNo: 'MSKU1234567',
      blId: 2,
      containerTypeCode: '40HC',
      sealNo: 'S1',
    });
    expect(request.post).toHaveBeenNthCalledWith(2, '/containers/4/transition', { action: 'pick' });
    expect(request.post).toHaveBeenNthCalledWith(3, '/containers/4/transition', {
      action: 'exception',
      reason: '柜损',
    });
  });
});
