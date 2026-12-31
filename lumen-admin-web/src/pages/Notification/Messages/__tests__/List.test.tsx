/**
 * pages/Notification/Messages/List — RTL 测试（Iteration 4.57）.
 *
 * 锁：列表渲染（消息编号/渠道/状态/重试次数）；详情抽屉；仅 DEAD/RETRYING 行显示重试；
 * 无重试权限隐藏重试；无列表权限 403。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/notification/notification', () => ({
  notificationService: {
    messagePage: vi.fn(),
    messageDetail: vi.fn(),
    retryMessage: vi.fn(),
    unsubscribePage: vi.fn(),
    restoreUnsubscribe: vi.fn(),
  },
  NOTIFICATION_PERMS: {
    messageList: 'notification:message:list',
    messageView: 'notification:message:view',
    messageRetry: 'notification:message:retry',
    unsubscribeList: 'notification:unsubscribe:list',
    unsubscribeManage: 'notification:unsubscribe:manage',
  },
  default: {},
}));

import { notificationService } from '@/services/notification/notification';
import NotificationMessagesPage from '@/pages/Notification/Messages/List';
import { renderPage } from '@/test/renderPage';

const ALL_PERMS = [
  'notification:message:list',
  'notification:message:view',
  'notification:message:retry',
  'notification:unsubscribe:list',
  'notification:unsubscribe:manage',
];

const sentRow = {
  id: 1,
  messageNo: 'NTF20261231-0001',
  templateCode: 'ORDER_STATUS',
  channel: 'EMAIL',
  locale: 'zh-CN',
  receiverAddr: 'alice@example.com',
  status: 'SENT',
  retryCount: 0,
  maxRetry: 3,
  subject: '委托单 NTF-1 状态更新：CONFIRMED',
  content: '您的委托单 NTF-1 状态已由 DRAFT 变更为 CONFIRMED。',
  dedupKey: '1:evt-1:ORDER_STATUS:EMAIL:alice@example.com',
  createdAt: '2026-12-31 10:00:00',
};

const deadRow = {
  id: 2,
  messageNo: 'NTF20261231-0002',
  templateCode: 'EXCEPTION_ESCALATED',
  channel: 'SMS',
  receiverAddr: '13900000001',
  status: 'DEAD',
  retryCount: 3,
  maxRetry: 3,
  lastError: 'smtp 421 simulated',
  createdAt: '2026-12-31 10:05:00',
};

describe('pages/Notification/Messages/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(notificationService.messagePage).mockResolvedValue({
      records: [sentRow, deadRow],
      total: 2,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders message rows with channel/status/retry counters', async () => {
    renderPage(<NotificationMessagesPage />, ALL_PERMS);

    expect(await screen.findByText('NTF20261231-0001')).toBeInTheDocument();
    expect(screen.getByText('NTF20261231-0002')).toBeInTheDocument();
    expect(screen.getByText('alice@example.com')).toBeInTheDocument();
    expect(screen.getByText('13900000001')).toBeInTheDocument();
    expect(screen.getByText('0/3')).toBeInTheDocument();
    expect(screen.getByText('3/3')).toBeInTheDocument();
    expect(screen.getAllByText('已发送').length).toBeGreaterThan(0);
    expect(screen.getAllByText('死信').length).toBeGreaterThan(0);
    // 状态/渠道筛选字段存在
    expect(screen.getAllByText('状态').length).toBeGreaterThan(0);
    expect(screen.getAllByText('渠道').length).toBeGreaterThan(0);
  }, 60000);

  it('opens detail drawer with subject/content/lastError', async () => {
    vi.mocked(notificationService.messageDetail).mockResolvedValue(sentRow as never);
    renderPage(<NotificationMessagesPage />, ALL_PERMS);
    await screen.findByText('NTF20261231-0001');

    const detailButtons = screen.getAllByRole('button', { name: '详情' });
    fireEvent.click(detailButtons[0]);

    await waitFor(() => expect(notificationService.messageDetail).toHaveBeenCalledWith(1));
    expect(await screen.findByText('委托单 NTF-1 状态更新：CONFIRMED')).toBeInTheDocument();
    expect(screen.getByText('您的委托单 NTF-1 状态已由 DRAFT 变更为 CONFIRMED。')).toBeInTheDocument();
    expect(
      screen.getByText('1:evt-1:ORDER_STATUS:EMAIL:alice@example.com'),
    ).toBeInTheDocument();
  }, 60000);

  it('shows retry only for RETRYING/DEAD rows and calls retryMessage', async () => {
    vi.mocked(notificationService.retryMessage).mockResolvedValue({ ...deadRow, status: 'SENT' } as never);
    renderPage(<NotificationMessagesPage />, ALL_PERMS);
    await screen.findByText('NTF20261231-0002');

    const retryButtons = screen.getAllByRole('button', { name: '重试' });
    expect(retryButtons).toHaveLength(1);
    fireEvent.click(retryButtons[0]);

    await waitFor(() => expect(notificationService.retryMessage).toHaveBeenCalledWith(2));
    await waitFor(() => expect(notificationService.messagePage).toHaveBeenCalledTimes(2));
  }, 60000);

  it('hides retry without retry permission and shows 403 without list permission', async () => {
    renderPage(<NotificationMessagesPage />, [
      'notification:message:list',
      'notification:message:view',
    ]);
    await screen.findByText('NTF20261231-0002');
    expect(screen.queryByRole('button', { name: '重试' })).toBeNull();

    renderPage(<NotificationMessagesPage />, []);
    expect(await screen.findByText('无权访问')).toBeInTheDocument();
    expect(document.body.textContent).toContain('notification:message:list');
  }, 60000);
});
