/**
 * 4.64 — portalTicketService 端点与响应解包单测（客户门户工单自助）.
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { http } from '../http';

vi.mock('../http');

import {
  portalTicketService,
  TICKET_STATUS_LABEL,
  TICKET_TYPE_LABEL,
  TICKET_PRIORITY_LABEL,
} from '../portalTicketService';

describe('portalTicketService (4.64)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('create() POSTs /customer/tickets（不收 orderId/exceptionId，source 由后端强制）', async () => {
    const view = { id: 1, ticketNo: 'TK-1', source: 'PORTAL', status: 'NEW' };
    (http.post as any).mockResolvedValue({ data: { code: 0, data: view } });

    const result = await portalTicketService.create({
      title: '货物破损',
      description: '箱损',
      ticketType: 'COMPLAINT',
      priority: 'HIGH',
    });

    expect((http.post as any).mock.calls[0][0]).toBe('/customer/tickets');
    expect((http.post as any).mock.calls[0][1]).toEqual({
      title: '货物破损',
      description: '箱损',
      ticketType: 'COMPLAINT',
      priority: 'HIGH',
    });
    expect(result).toEqual(view);
  });

  it('page() GETs /customer/tickets 并透传 current/size 与可选筛选', async () => {
    const page = { records: [{ id: 1 }], total: 1, pageNum: 1, pageSize: 20 };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: page } });

    const result = await portalTicketService.list();
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/tickets');
    expect((http.get as any).mock.calls[0][1]).toEqual({
      params: { current: 1, size: 20 },
    });
    expect(result).toEqual(page);

    await portalTicketService.list(2, 10, { status: 'NEW', keyword: '货损' });
    expect((http.get as any).mock.calls[1][1]).toEqual({
      params: { current: 2, size: 10, status: 'NEW', keyword: '货损' },
    });
  });

  it('get() GETs /customer/tickets/{id}（含 logs）', async () => {
    const row = { id: 7, ticketNo: 'TK-7', logs: [{ id: 1, action: 'CREATE' }] };
    (http.get as any).mockResolvedValue({ data: { code: 0, data: row } });

    const result = await portalTicketService.get(7);
    expect((http.get as any).mock.calls[0][0]).toBe('/customer/tickets/7');
    expect(result).toEqual(row);
  });

  it('rate() POSTs /customer/tickets/{id}/rate', async () => {
    (http.post as any).mockResolvedValue({ data: { code: 0, data: { id: 7 } } });

    await portalTicketService.rate(7, 5, '很满意');
    expect((http.post as any).mock.calls[0][0]).toBe('/customer/tickets/7/rate');
    expect((http.post as any).mock.calls[0][1]).toEqual({ rating: 5, comment: '很满意' });
  });

  it('comment() POSTs /customer/tickets/{id}/comment', async () => {
    (http.post as any).mockResolvedValue({ data: { code: 0, data: { id: 7 } } });

    await portalTicketService.comment(7, '补充：运单号 SF123');
    expect((http.post as any).mock.calls[0][0]).toBe('/customer/tickets/7/comment');
    expect((http.post as any).mock.calls[0][1]).toEqual({ content: '补充：运单号 SF123' });
  });

  it('label maps cover all backend enums', () => {
    expect(Object.keys(TICKET_STATUS_LABEL).sort()).toEqual(
      ['NEW', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED', 'CANCELLED'].sort(),
    );
    expect(Object.keys(TICKET_TYPE_LABEL).sort()).toEqual(
      ['COMPLAINT', 'INQUIRY', 'CLAIM', 'SUGGESTION', 'OTHER'].sort(),
    );
    expect(Object.keys(TICKET_PRIORITY_LABEL).sort()).toEqual(
      ['LOW', 'NORMAL', 'HIGH', 'URGENT'].sort(),
    );
  });
});
