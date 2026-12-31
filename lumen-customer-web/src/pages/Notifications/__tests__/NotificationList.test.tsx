/**
 * 4.57 — 门户消息中心页面测试：未读高亮/标为已读/全部已读/退订邮件与短信。
 */

import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('../../../services/portalNotificationService', () => ({
  portalNotificationService: {
    list: vi.fn(),
    unreadCount: vi.fn(),
    markRead: vi.fn(),
    markAllRead: vi.fn(),
    unsubscribe: vi.fn(),
  },
}));

import { portalNotificationService } from '../../../services/portalNotificationService';
import NotificationList from '../NotificationList';

const listMock = vi.mocked(portalNotificationService.list);
const unreadMock = vi.mocked(portalNotificationService.unreadCount);
const markReadMock = vi.mocked(portalNotificationService.markRead);
const markAllMock = vi.mocked(portalNotificationService.markAllRead);
const unsubMock = vi.mocked(portalNotificationService.unsubscribe);

const UNREAD = {
  id: 101,
  messageNo: 'NTF20261231-0001',
  templateCode: 'ORDER_STATUS',
  channel: 'IN_APP',
  subject: '您的委托单已确认',
  content: '正文一',
  status: 'SENT',
  readAt: null,
  createdAt: '2026-12-31 10:00:00',
};

const READ = {
  ...UNREAD,
  id: 102,
  messageNo: 'NTF20261231-0002',
  subject: '历史消息',
  content: '正文二',
  readAt: '2026-12-30 09:00:00',
  createdAt: '2026-12-30 09:00:00',
};

describe('pages/Notifications/NotificationList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    listMock.mockResolvedValue({
      records: [UNREAD, READ],
      total: 2,
      pageNum: 1,
      pageSize: 20,
    });
    unreadMock.mockResolvedValue({ count: 1 });
  });

  it('renders rows with unread marker/count and only unread rows have mark-read', async () => {
    render(<NotificationList />);

    expect(await screen.findByText('您的委托单已确认')).toBeInTheDocument();
    expect(screen.getByText('历史消息')).toBeInTheDocument();
    expect(screen.getByText('正文一')).toBeInTheDocument();
    expect(screen.getByTestId('unread-count')).toHaveTextContent('1');
    expect(screen.getAllByText('未读')).toHaveLength(1);
    expect(screen.getAllByRole('button', { name: '标为已读' })).toHaveLength(1);
  });

  it('marks a single message read and reloads', async () => {
    markReadMock.mockResolvedValue({ ...UNREAD, readAt: '2026-12-31 11:00:00' });
    const user = userEvent.setup();
    render(<NotificationList />);
    await screen.findByText('您的委托单已确认');

    await user.click(screen.getByRole('button', { name: '标为已读' }));

    await waitFor(() => expect(markReadMock).toHaveBeenCalledWith(101));
    await waitFor(() => expect(listMock).toHaveBeenCalledTimes(2));
  });

  it('marks all read and unsubscribes email / sms', async () => {
    markAllMock.mockResolvedValue({ updated: 1 });
    unsubMock.mockResolvedValue({
      id: 1,
      channel: 'EMAIL',
      receiverAddr: 'a@b.com',
    });
    const user = userEvent.setup();
    render(<NotificationList />);
    await screen.findByText('您的委托单已确认');

    await user.click(screen.getByRole('button', { name: /全部已读/ }));
    await waitFor(() => expect(markAllMock).toHaveBeenCalledTimes(1));

    await user.click(screen.getByRole('button', { name: /退订邮件/ }));
    await user.click(screen.getByRole('button', { name: /退订短信/ }));

    await waitFor(() => expect(unsubMock).toHaveBeenCalledWith('EMAIL'));
    await waitFor(() => expect(unsubMock).toHaveBeenCalledWith('SMS'));
  });
});
