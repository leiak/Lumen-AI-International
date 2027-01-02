/**
 * 4.64 — 门户「我的工单」列表页测试：渲染/筛选/新建工单 Modal。
 */

import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalTicketService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalTicketService')>();
  return {
    ...actual,
    portalTicketService: {
      list: vi.fn(),
      create: vi.fn(),
      get: vi.fn(),
      rate: vi.fn(),
      comment: vi.fn(),
    },
  };
});

import { portalTicketService } from '../../../services/portalTicketService';
import TicketList from '../TicketList';

const listMock = vi.mocked(portalTicketService.list);
const createMock = vi.mocked(portalTicketService.create);

const TICKETS = [
  {
    id: 11,
    ticketNo: 'TK20270101-0001',
    title: '货物破损投诉',
    ticketType: 'COMPLAINT',
    priority: 'HIGH',
    status: 'IN_PROGRESS',
    createdAt: '2027-01-01 10:00:00',
  },
  {
    id: 12,
    ticketNo: 'TK20270101-0002',
    title: '咨询运费',
    ticketType: 'INQUIRY',
    priority: 'NORMAL',
    status: 'RESOLVED',
    createdAt: '2027-01-01 11:00:00',
  },
];

function renderPage(path = '/tickets') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/tickets" element={<TicketList />} />
        <Route path="/tickets/:id" element={<div>ticket detail</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('pages/Tickets/TicketList (4.64)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    listMock.mockResolvedValue({ records: TICKETS, total: 2, pageNum: 1, pageSize: 20 });
  });

  it('renders ticket rows with labels and links to detail', async () => {
    renderPage();

    expect(await screen.findByText('TK20270101-0001')).toBeInTheDocument();
    expect(screen.getByText('货物破损投诉')).toBeInTheDocument();
    expect(screen.getByText('投诉')).toBeInTheDocument();
    expect(screen.getByText('处理中')).toBeInTheDocument();
    expect(screen.getByText('咨询运费')).toBeInTheDocument();
    expect(screen.getByText('已解决')).toBeInTheDocument();
  });

  it('keyword search reloads with keyword param', async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('TK20270101-0001');

    await user.type(screen.getByPlaceholderText('搜索工单号/标题'), '货损');
    await user.click(screen.getByRole('button', { name: /查\s*询/ }));

    await waitFor(() => {
      expect(listMock).toHaveBeenLastCalledWith(1, 20, { keyword: '货损' });
    });
  });

  it('create modal submits and reloads', async () => {
    createMock.mockResolvedValue({ id: 99, ticketNo: 'TK20270101-0099' } as never);
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('TK20270101-0001');

    await user.click(screen.getByRole('button', { name: /新建工单/ }));
    expect(await screen.findByPlaceholderText('请输入工单标题')).toBeInTheDocument();

    await user.type(screen.getByPlaceholderText('请输入工单标题'), '包裹遗失');
    await user.click(screen.getByRole('button', { name: /提\s*交/ }));

    await waitFor(() => {
      expect(createMock).toHaveBeenCalledWith(
        expect.objectContaining({ title: '包裹遗失' }),
      );
    });
    await waitFor(() => {
      expect(listMock).toHaveBeenCalledTimes(2);
    });
  });
});
