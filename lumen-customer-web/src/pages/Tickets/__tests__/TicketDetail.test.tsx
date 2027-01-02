/**
 * 4.64 — 门户工单详情页测试：渲染/满意度评价（仅一次）/补充说明。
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
import type { PortalTicketView } from '../../../services/portalTicketService';
import TicketDetail from '../TicketDetail';

const getMock = vi.mocked(portalTicketService.get);
const rateMock = vi.mocked(portalTicketService.rate);
const commentMock = vi.mocked(portalTicketService.comment);

const BASE = {
  id: 11,
  ticketNo: 'TK20270101-0001',
  title: '货物破损投诉',
  description: '箱内货物破损',
  ticketType: 'COMPLAINT',
  source: 'PORTAL',
  priority: 'HIGH',
  customerId: 42,
  assigneeName: '客服小王',
};

function detail(over: Record<string, unknown>): PortalTicketView {
  return { ...BASE, satisfactionRating: null, logs: [], ...over } as unknown as PortalTicketView;
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/tickets/11']}>
      <Routes>
        <Route path="/tickets/:id" element={<TicketDetail />} />
        <Route path="/tickets" element={<div>ticket list</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('pages/Tickets/TicketDetail (4.64)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders descriptions and progress timeline', async () => {
    getMock.mockResolvedValue(
      detail({
        status: 'IN_PROGRESS',
        satisfactionRating: null,
        logs: [
          { id: 1, action: 'CREATE', fromStatus: 'NEW', toStatus: 'NEW', content: null, createdAt: '2027-01-01 10:00:00' },
          { id: 2, action: 'START', fromStatus: 'ASSIGNED', toStatus: 'IN_PROGRESS', content: null, createdAt: '2027-01-01 11:00:00' },
        ],
      }),
    );
    renderPage();

    expect(await screen.findByText('TK20270101-0001')).toBeInTheDocument();
    expect(screen.getByText('货物破损投诉')).toBeInTheDocument();
    expect(screen.getByText('客服小王')).toBeInTheDocument();
    expect(screen.getByText(/开始处理/)).toBeInTheDocument();
    // 评价入口：IN_PROGRESS 不显示
    expect(screen.queryByRole('button', { name: '评价服务' })).not.toBeInTheDocument();
    // 未取消：可补充说明
    expect(screen.getByRole('button', { name: '补充说明' })).toBeInTheDocument();
  });

  it('RESOLVED & unrated shows rate entry; submit calls rate and reloads', async () => {
    getMock.mockResolvedValue(
      detail({ status: 'RESOLVED', resolution: '已补发', satisfactionRating: null }),
    );
    rateMock.mockResolvedValue(detail({ status: 'RESOLVED', satisfactionRating: 5 }));
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('TK20270101-0001');

    await user.click(screen.getByRole('button', { name: '评价服务' }));
    expect(await screen.findByText('满意度评价')).toBeInTheDocument();

    // 选择 5 分（Select 选项「5 分 · 非常满意」）
    await user.click(screen.getByRole('combobox'));
    await user.click(await screen.findByText(/非常满意/));
    await user.type(screen.getByPlaceholderText('评语（选填）'), '处理很快');
    await user.click(screen.getByRole('button', { name: /提\s*交/ }));

    await waitFor(() => {
      expect(rateMock).toHaveBeenCalledWith(11, 5, '处理很快');
    });
    await waitFor(() => {
      expect(getMock).toHaveBeenCalledTimes(2);
    });
  });

  it('already rated hides rate entry; comment posts and reloads', async () => {
    getMock.mockResolvedValue(
      detail({ status: 'CLOSED', resolution: '已补发', satisfactionRating: 4, ratedAt: '2027-01-02 09:00:00' }),
    );
    commentMock.mockResolvedValue(detail({ status: 'CLOSED', satisfactionRating: 4 }));
    const user = userEvent.setup();
    renderPage();
    await screen.findByText('TK20270101-0001');

    expect(screen.queryByRole('button', { name: '评价服务' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '补充说明' }));
    await user.type(await screen.findByPlaceholderText('请输入补充说明内容'), '补充：运单号 SF123');
    await user.click(screen.getByRole('button', { name: /提\s*交/ }));

    await waitFor(() => {
      expect(commentMock).toHaveBeenCalledWith(11, '补充：运单号 SF123');
    });
    await waitFor(() => {
      expect(getMock).toHaveBeenCalledTimes(2);
    });
  });

  it('CANCELLED hides both rate and comment entries', async () => {
    getMock.mockResolvedValue(
      detail({ status: 'CANCELLED', cancelReason: '重复提交', satisfactionRating: null }),
    );
    renderPage();
    await screen.findByText('TK20270101-0001');

    expect(screen.queryByRole('button', { name: '评价服务' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '补充说明' })).not.toBeInTheDocument();
  });
});
