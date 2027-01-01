/**
 * services/cs/ticket.ts — smoke tests (Iteration 4.61).
 *
 * 锁权限常量 8 个、文案表、12 个端点路径/请求体、page 参数 current/size 转换。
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
    ApiEnvelope: class {},
    ApiError: class extends Error {},
  };
});

import { request } from '@/services/request';
import {
  TICKET_PERMS,
  TICKET_TYPE_LABEL,
  TICKET_SOURCE_LABEL,
  TICKET_PRIORITY_LABEL,
  TICKET_STATUS_LABEL,
  TICKET_ACTION_LABEL,
  ticketService,
} from '@/services/cs/ticket';

describe('ticketService', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('exposes cs:ticket:* permission constants (8 keys)', () => {
    expect(TICKET_PERMS).toEqual({
      list: 'cs:ticket:list',
      view: 'cs:ticket:view',
      create: 'cs:ticket:create',
      assign: 'cs:ticket:assign',
      handle: 'cs:ticket:handle',
      close: 'cs:ticket:close',
      escalate: 'cs:ticket:escalate',
      rate: 'cs:ticket:rate',
    });
  });

  it('exposes enum label tables', () => {
    expect(TICKET_TYPE_LABEL.COMPLAINT).toBe('投诉');
    expect(TICKET_SOURCE_LABEL.PORTAL).toBe('门户');
    expect(TICKET_PRIORITY_LABEL.URGENT).toBe('紧急');
    expect(TICKET_STATUS_LABEL.IN_PROGRESS).toBe('处理中');
    expect(TICKET_ACTION_LABEL.ESCALATE).toBe('升级');
    expect(TICKET_ACTION_LABEL.RATE).toBe('满意度回访');
  });

  it('page() GETs /cs/tickets with pageNum/pageSize converted to current/size', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({
      records: [],
      total: 0,
      pageNum: 1,
      pageSize: 20,
    });
    await ticketService.page({
      pageNum: 2,
      pageSize: 10,
      status: 'NEW',
      priority: 'HIGH',
      ticketType: 'COMPLAINT',
      assigneeId: 7,
      keyword: 'TK',
    });
    const [path, opts] = vi.mocked(request.get).mock.calls[0];
    expect(path).toBe('/cs/tickets');
    expect(opts?.params).toEqual({
      current: 2,
      size: 10,
      status: 'NEW',
      priority: 'HIGH',
      ticketType: 'COMPLAINT',
      assigneeId: 7,
      keyword: 'TK',
    });
  });

  it('detail() GETs /cs/tickets/{id}', async () => {
    vi.mocked(request.get).mockResolvedValueOnce({ id: 7, ticketNo: 'TK20270101-0001' });
    const res = await ticketService.detail(7);
    expect(vi.mocked(request.get).mock.calls[0][0]).toBe('/cs/tickets/7');
    expect(res.ticketNo).toBe('TK20270101-0001');
  });

  it('assignees() GETs /cs/tickets/assignees', async () => {
    vi.mocked(request.get).mockResolvedValueOnce([{ id: 1, username: 'admin', displayName: '超级管理员' }]);
    const res = await ticketService.assignees();
    expect(vi.mocked(request.get).mock.calls[0][0]).toBe('/cs/tickets/assignees');
    expect(res[0].displayName).toBe('超级管理员');
  });

  it('create() POSTs /cs/tickets with payload', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.create({ title: '货损投诉', ticketType: 'COMPLAINT' });
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({
      title: '货损投诉',
      ticketType: 'COMPLAINT',
    });
  });

  it('assign() POSTs {assigneeId}', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.assign(7, 2);
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/assign');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({ assigneeId: 2 });
  });

  it('start() POSTs empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.start(7);
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/start');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({});
  });

  it('resolve() POSTs {resolution}', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.resolve(7, '已退款');
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/resolve');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({ resolution: '已退款' });
  });

  it('close() POSTs empty body', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.close(7);
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/close');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({});
  });

  it('cancel() and escalate() POST reason', async () => {
    vi.mocked(request.post).mockResolvedValue({ id: 7 });
    await ticketService.cancel(7, '重复提交');
    await ticketService.escalate(7, '客户催办');
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/cancel');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({ reason: '重复提交' });
    expect(vi.mocked(request.post).mock.calls[1][0]).toBe('/cs/tickets/7/escalate');
    expect(vi.mocked(request.post).mock.calls[1][1]).toEqual({ reason: '客户催办' });
  });

  it('rate() POSTs rating and optional comment', async () => {
    vi.mocked(request.post).mockResolvedValue({ id: 7 });
    await ticketService.rate(7, 5);
    await ticketService.rate(7, 4, '还可以');
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/rate');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({ rating: 5 });
    expect(vi.mocked(request.post).mock.calls[1][1]).toEqual({ rating: 4, comment: '还可以' });
  });

  it('comment() POSTs {content}', async () => {
    vi.mocked(request.post).mockResolvedValueOnce({ id: 7 });
    await ticketService.comment(7, '已联系客户');
    expect(vi.mocked(request.post).mock.calls[0][0]).toBe('/cs/tickets/7/comment');
    expect(vi.mocked(request.post).mock.calls[0][1]).toEqual({ content: '已联系客户' });
  });
});
