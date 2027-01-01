/**
 * 4.60 — portalBookingService 端点与响应解包单测（客户侧订舱/单证只读）.
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import {
  portalBookingService,
  BOOKING_STATUS_LABEL,
  BL_STATUS_LABEL,
  CONTAINER_STATUS_LABEL,
} from '../portalBookingService';

describe('portalBookingService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('list() GETs /customer/bookings and passes optional status', async () => {
    const rows = [{ id: 3, bookingNo: 'BK-3', bookingStatus: 'CONFIRMED' }];
    (http.get as any).mockResolvedValue({ data: { code: 0, data: rows } });

    const result = await portalBookingService.list();
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/bookings');
    expect((http.get as any).mock.calls[0][1]).toEqual({ params: {} });
    expect(result).toEqual(rows);

    await portalBookingService.list('CONFIRMED');
    expect((http.get as any).mock.calls[1][1]).toEqual({ params: { status: 'CONFIRMED' } });
  });

  it('detail() GETs /customer/bookings/{id}', async () => {
    const row = { id: 3, bookingNo: 'BK-3', bookingStatus: 'CONFIRMED' };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalBookingService.detail(3);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/bookings/3');
    expect(result).toEqual(row);
  });

  it('document lists GET the owned booking sub-resources', async () => {
    (http.get as any).mockResolvedValue({ data: { code: 0, data: [] } });

    await portalBookingService.listBls(3);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/bookings/3/bls');
    await portalBookingService.listSis(3);
    expect((http.get as any).mock.calls[1][0]).toBe('/customer/bookings/3/sis');
    await portalBookingService.listContainers(3);
    expect((http.get as any).mock.calls[2][0]).toBe('/customer/bookings/3/containers');
  });

  it('getBl/confirmBl/returnBl hit /customer/bl/{id} endpoints', async () => {
    (http.get as any).mockResolvedValue({ data: { code: 0, data: { id: 9, blStatus: 'DRAFT' } } });
    (http.post as any).mockResolvedValue({ data: { code: 0, data: {} } });

    await portalBookingService.getBl(9);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/bl/9');
    await portalBookingService.confirmBl(9);
    expect((http.post as any).mock.calls[0][0]).toBe('/customer/bl/9/confirm');
    await portalBookingService.returnBl(9, '收货人不一致');
    expect((http.post as any).mock.calls[1][0]).toBe('/customer/bl/9/return');
    expect((http.post as any).mock.calls[1][1]).toEqual({ reason: '收货人不一致' });
  });

  it('exposes zh labels for booking/bl/container statuses', () => {
    expect(BOOKING_STATUS_LABEL.CONFIRMED).toBe('已确认');
    expect(BL_STATUS_LABEL.PENDING_CONFIRM).toBe('待客户确认');
    expect(CONTAINER_STATUS_LABEL.GATED_IN).toBe('已进港');
  });
});
