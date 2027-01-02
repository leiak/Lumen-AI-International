/**
 * pages/Cs/Tickets/List — RTL 测试（Iteration 4.61）.
 *
 * 锁：列表渲染（工单号/标题/优先级/状态/已升级标记/处理人）；新建工单 Modal → create；
 * 无 list 权限 403；无 create 权限隐藏新建按钮。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/cs/ticket', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/cs/ticket')>();
  return {
    ...actual,
    ticketService: {
      page: vi.fn(),
      detail: vi.fn(),
      assignees: vi.fn(),
      create: vi.fn(),
      assign: vi.fn(),
      start: vi.fn(),
      resolve: vi.fn(),
      close: vi.fn(),
      cancel: vi.fn(),
      escalate: vi.fn(),
      rate: vi.fn(),
      comment: vi.fn(),
    },
  };
});

import { ticketService } from '@/services/cs/ticket';
import CsTicketList from '@/pages/Cs/Tickets/List';
import { renderPage } from '@/test/renderPage';

const ALL_PERMS = [
  'cs:ticket:list',
  'cs:ticket:view',
  'cs:ticket:create',
  'cs:ticket:assign',
  'cs:ticket:handle',
  'cs:ticket:close',
  'cs:ticket:escalate',
  'cs:ticket:rate',
];

const newRow = {
  id: 7,
  ticketNo: 'TK20270101-0001',
  title: '货物破损投诉',
  ticketType: 'COMPLAINT',
  source: 'PHONE',
  priority: 'HIGH',
  status: 'NEW',
  escalated: false,
  escalationLevel: 0,
  slaResponseDeadline: '2027-01-01T14:00:00',
  slaResolveDeadline: '2027-01-02T10:00:00',
  slaResponseBreached: false,
  slaResolveBreached: false,
  createdAt: '2027-01-01 10:00:00',
};

const escalatedRow = {
  ...newRow,
  id: 8,
  ticketNo: 'TK20270101-0002',
  title: '催办索赔',
  ticketType: 'CLAIM',
  source: 'EMAIL',
  priority: 'URGENT',
  status: 'IN_PROGRESS',
  assigneeName: '客服小王',
  escalated: true,
  escalationLevel: 2,
};

describe('pages/Cs/Tickets/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(ticketService.page).mockResolvedValue({
      records: [newRow, escalatedRow],
      total: 2,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders ticket rows with status, escalated tag and assignee', async () => {
    renderPage(<CsTicketList />, ALL_PERMS);

    expect(await screen.findByText('TK20270101-0001')).toBeInTheDocument();
    expect(screen.getByText('TK20270101-0002')).toBeInTheDocument();
    expect(screen.getByText('货物破损投诉')).toBeInTheDocument();
    expect(screen.getByText('客服小王')).toBeInTheDocument();
    expect(screen.getAllByText('已升级').length).toBeGreaterThan(0);
    expect(screen.getAllByText('新建').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: '新建工单' })).toBeInTheDocument();
    // 4.66 SLA 列：未超时显示「正常」+ 解决时限
    expect(screen.getAllByText('正常').length).toBeGreaterThan(0);
    expect(screen.getAllByText('2027-01-02 10:00').length).toBeGreaterThan(0);
  }, 60000);

  it('marks SLA breached rows with red tags', async () => {
    vi.mocked(ticketService.page).mockResolvedValue({
      records: [{ ...newRow, slaResolveBreached: true, slaResolveDeadline: '2027-01-01T10:00:00' }],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
    renderPage(<CsTicketList />, ALL_PERMS);

    expect(await screen.findByText('解决超时')).toBeInTheDocument();
    expect(screen.queryByText('正常')).not.toBeInTheDocument();
  }, 60000);

  it('opens create modal and posts payload via ticketService.create', async () => {
    vi.mocked(ticketService.create).mockResolvedValue({ ...newRow, id: 9 } as never);
    renderPage(<CsTicketList />, ALL_PERMS);
    await screen.findByText('TK20270101-0001');

    fireEvent.click(screen.getByRole('button', { name: '新建工单' }));
    fireEvent.change(await screen.findByLabelText('标题'), {
      target: { value: '新投诉工单' },
    });
    fireEvent.click(screen.getByRole('button', { name: /确\s*定/ }));

    await waitFor(() =>
      expect(ticketService.create).toHaveBeenCalledWith(
        expect.objectContaining({
          title: '新投诉工单',
          ticketType: 'COMPLAINT',
          source: 'PHONE',
          priority: 'NORMAL',
        }),
      ),
    );
    await waitFor(() => expect(ticketService.page).toHaveBeenCalledTimes(2));
  }, 60000);

  it('hides create button without create permission and shows 403 without list permission', async () => {
    renderPage(<CsTicketList />, ['cs:ticket:list']);
    await screen.findByText('TK20270101-0001');
    expect(screen.queryByRole('button', { name: '新建工单' })).toBeNull();

    renderPage(<CsTicketList />, []);
    expect(await screen.findByText('无权访问')).toBeInTheDocument();
    expect(document.body.textContent).toContain('cs:ticket:list');
  }, 60000);
});
