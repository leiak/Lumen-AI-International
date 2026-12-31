/**
 * pages/Notification/Unsubscribes/List — RTL 测试（Iteration 4.57）.
 *
 * 锁：列表渲染（渠道/地址/原因）；恢复订阅确认调用 restoreUnsubscribe；
 * 无管理权限隐藏恢复按钮；无列表权限 403。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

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
import NotificationUnsubscribesPage from '@/pages/Notification/Unsubscribes/List';
import { renderPage } from '@/test/renderPage';

const ALL_PERMS = ['notification:unsubscribe:list', 'notification:unsubscribe:manage'];

const unsubRow = {
  id: 9,
  channel: 'EMAIL',
  receiverAddr: 'alice@example.com',
  reason: '不想收邮件',
  createdAt: '2026-12-31 11:00:00',
};

describe('pages/Notification/Unsubscribes/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(notificationService.unsubscribePage).mockResolvedValue({
      records: [unsubRow],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders unsubscribe rows with channel/address/reason', async () => {
    renderPage(<NotificationUnsubscribesPage />, ALL_PERMS);

    expect(await screen.findByText('alice@example.com')).toBeInTheDocument();
    expect(screen.getByText('不想收邮件')).toBeInTheDocument();
    expect(screen.getAllByText('邮件').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: '恢复订阅' })).toBeInTheDocument();
  }, 60000);

  it('restores subscription after confirm and reloads', async () => {
    vi.mocked(notificationService.restoreUnsubscribe).mockResolvedValue(undefined as never);
    renderPage(<NotificationUnsubscribesPage />, ALL_PERMS);
    await screen.findByText('alice@example.com');

    fireEvent.click(screen.getByRole('button', { name: '恢复订阅' }));
    const pop = await waitFor(() => {
      const el = document.querySelector('.ant-popover');
      expect(el).not.toBeNull();
      return el as HTMLElement;
    });
    fireEvent.click(within(pop).getByRole('button', { name: /恢\s*复/ }));

    await waitFor(() => expect(notificationService.restoreUnsubscribe).toHaveBeenCalledWith(9));
    await waitFor(() => expect(notificationService.unsubscribePage).toHaveBeenCalledTimes(2));
  }, 60000);

  it('hides restore without manage permission and shows 403 without list permission', async () => {
    renderPage(<NotificationUnsubscribesPage />, ['notification:unsubscribe:list']);
    await screen.findByText('alice@example.com');
    expect(screen.queryByRole('button', { name: '恢复订阅' })).toBeNull();

    renderPage(<NotificationUnsubscribesPage />, []);
    expect(await screen.findByText('无权访问')).toBeInTheDocument();
    expect(document.body.textContent).toContain('notification:unsubscribe:list');
  }, 60000);
});
