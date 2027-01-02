/**
 * pages/Cs/Tickets/Detail — RTL 测试（Iteration 4.61）.
 *
 * 锁：详情字段与处理流水；按状态显示动作（分派/开始处理/解决/满意度回访/关闭）；
 * 分派 Select 选择处理人 → assign；解决填方案 → resolve；满意度回访 → rate；无 view 权限 403。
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
import CsTicketDetail from '@/pages/Cs/Tickets/Detail';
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

const base = {
  id: 7,
  ticketNo: 'TK20270101-0001',
  title: '货物破损投诉',
  description: '箱内货物破损',
  ticketType: 'COMPLAINT',
  source: 'PHONE',
  priority: 'HIGH',
  status: 'NEW',
  escalated: false,
  escalationLevel: 0,
  createdByName: '超级管理员',
  slaResponseDeadline: '2027-01-01T14:00:00',
  slaResolveDeadline: '2027-01-02T10:00:00',
  slaResponseBreached: false,
  slaResolveBreached: true,
  createdAt: '2027-01-01 10:00:00',
  logs: [
    {
      id: 1,
      action: 'CREATE',
      fromStatus: 'NEW',
      toStatus: 'NEW',
      operatorId: 1,
      operatorName: '超级管理员',
      content: null,
      createdAt: '2027-01-01 10:00:00',
    },
  ],
};

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<CsTicketDetail />, perms, {
    initialEntries: ['/cs/tickets/7'],
    routePath: '/cs/tickets/:id',
  });
}

describe('pages/Cs/Tickets/Detail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(ticketService.detail).mockResolvedValue(base as never);
    vi.mocked(ticketService.assignees).mockResolvedValue([
      { id: 2, username: 'agent', displayName: '客服小王' },
    ]);
    vi.mocked(ticketService.assign).mockResolvedValue({ ...base, status: 'ASSIGNED' } as never);
    vi.mocked(ticketService.start).mockResolvedValue({ ...base, status: 'IN_PROGRESS' } as never);
    vi.mocked(ticketService.resolve).mockResolvedValue({ ...base, status: 'RESOLVED' } as never);
    vi.mocked(ticketService.rate).mockResolvedValue({ ...base, status: 'RESOLVED' } as never);
    vi.mocked(ticketService.close).mockResolvedValue({ ...base, status: 'CLOSED' } as never);
  });

  it('renders detail fields and timeline logs', async () => {
    renderDetail();

    expect(await screen.findByText('TK20270101-0001')).toBeInTheDocument();
    expect(screen.getByText('货物破损投诉')).toBeInTheDocument();
    expect(screen.getByText('箱内货物破损')).toBeInTheDocument();
    expect(screen.getAllByText('超级管理员').length).toBeGreaterThan(0);
    expect(screen.getAllByText(/创建/).length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: /分\s*派/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /升\s*级/ })).toBeInTheDocument();
    // 4.66 SLA：时限与超时标签
    expect(screen.getAllByText('2027-01-02 10:00').length).toBeGreaterThan(0);
    expect(screen.getByText('解决超时')).toBeInTheDocument();
  }, 60000);

  it('assigns ticket via 分派 modal Select', async () => {
    renderDetail();
    await screen.findByText('TK20270101-0001');

    fireEvent.click(screen.getByRole('button', { name: /分\s*派/ }));
    const label = await screen.findByText('分派人');
    const selector = label.closest('.ant-form-item')?.querySelector('.ant-select-selector');
    expect(selector).not.toBeNull();
    fireEvent.mouseDown(selector as Element);
    fireEvent.click(await screen.findByTitle('客服小王'));
    fireEvent.click(screen.getByRole('button', { name: /确\s*定/ }));

    await waitFor(() => expect(ticketService.assign).toHaveBeenCalledWith(7, 2));
  }, 60000);

  it('starts ASSIGNED ticket directly', async () => {
    vi.mocked(ticketService.detail).mockResolvedValue({ ...base, status: 'ASSIGNED' } as never);
    renderDetail();
    await screen.findByText('TK20270101-0001');

    fireEvent.click(screen.getByRole('button', { name: '开始处理' }));
    await waitFor(() => expect(ticketService.start).toHaveBeenCalledWith(7));
  }, 60000);

  it('resolves IN_PROGRESS ticket with resolution text', async () => {
    vi.mocked(ticketService.detail).mockResolvedValue({ ...base, status: 'IN_PROGRESS' } as never);
    renderDetail();
    await screen.findByText('TK20270101-0001');

    fireEvent.click(screen.getByRole('button', { name: /解\s*决/ }));
    fireEvent.change(await screen.findByLabelText('解决方案'), {
      target: { value: '已退款并致歉' },
    });
    fireEvent.click(screen.getByRole('button', { name: /确\s*定/ }));

    await waitFor(() => expect(ticketService.resolve).toHaveBeenCalledWith(7, '已退款并致歉'));
  }, 60000);

  it('records satisfaction on RESOLVED unrated ticket and closes', async () => {
    vi.mocked(ticketService.detail).mockResolvedValue({
      ...base,
      status: 'RESOLVED',
      resolution: '已退款并致歉',
    } as never);
    renderDetail();
    await screen.findByText('TK20270101-0001');

    fireEvent.click(screen.getByRole('button', { name: '满意度回访' }));
    fireEvent.change(await screen.findByLabelText('评价内容'), {
      target: { value: '处理很及时' },
    });
    fireEvent.click(screen.getByRole('button', { name: /确\s*定/ }));
    await waitFor(() => expect(ticketService.rate).toHaveBeenCalledWith(7, 5, '处理很及时'));

    fireEvent.click(screen.getByRole('button', { name: '关闭工单' }));
    await waitFor(() => expect(ticketService.close).toHaveBeenCalledWith(7));
  }, 60000);

  it('shows 403 without view permission', async () => {
    renderDetail([]);
    expect(await screen.findByText('无权访问')).toBeInTheDocument();
    expect(document.body.textContent).toContain('cs:ticket:view');
  }, 60000);
});
