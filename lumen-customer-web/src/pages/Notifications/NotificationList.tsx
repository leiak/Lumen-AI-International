/**
 * 4.57 — 门户消息中心（站内信 IN_APP）.
 *
 * 列表（倒序、未读高亮/圆点、单条标为已读）、未读数、「全部已读」、
 * 「退订邮件」「退订短信」按当前用户邮箱/手机号写退订。
 */

import { useCallback, useEffect, useState } from 'react';
import { Alert, Avatar, Badge, Button, Card, List, Space, Tag, Typography, message } from 'antd';
import { BellOutlined } from '@ant-design/icons';
import { portalNotificationService } from '../../services/portalNotificationService';
import type { PortalNotificationMessage } from '../../services/portalNotificationService';
import { zhCN } from '../../locale/zh-CN';

const T = zhCN.notifications;

export default function NotificationList() {
  const [rows, setRows] = useState<PortalNotificationMessage[]>([]);
  const [total, setTotal] = useState(0);
  const [unread, setUnread] = useState(0);
  const [page, setPage] = useState(1);
  const [pageSize] = useState(20);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [data, count] = await Promise.all([
        portalNotificationService.list(page, pageSize, false),
        portalNotificationService.unreadCount(),
      ]);
      setRows(data.records ?? []);
      setTotal(data.total ?? 0);
      setUnread(count.count ?? 0);
      setError(null);
    } catch {
      setError(T.loadFailed);
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, [page, pageSize]);

  useEffect(() => {
    void load();
  }, [load]);

  const onMarkRead = async (id: number) => {
    try {
      await portalNotificationService.markRead(id);
      await load();
    } catch {
      message.error(T.markReadFailed);
    }
  };

  const onMarkAllRead = async () => {
    try {
      const res = await portalNotificationService.markAllRead();
      message.success(`${T.markAllDone} (${res.updated})`);
      await load();
    } catch {
      message.error(T.markReadFailed);
    }
  };

  const onUnsubscribe = async (channel: 'EMAIL' | 'SMS') => {
    try {
      await portalNotificationService.unsubscribe(channel);
      message.success(T.unsubscribeDone);
    } catch {
      message.error(T.unsubscribeFailed);
    }
  };

  return (
    <Card
      title={T.title}
      extra={
        <Space wrap>
          <span data-testid="unread-count">
            {T.unreadCount}: {unread}
          </span>
          <Badge count={unread} size="small" />
          <Button onClick={() => void onMarkAllRead()}>{T.markAllRead}</Button>
          <Button onClick={() => void onUnsubscribe('EMAIL')}>{T.unsubscribeEmail}</Button>
          <Button onClick={() => void onUnsubscribe('SMS')}>{T.unsubscribeSms}</Button>
        </Space>
      }
    >
      {error && (
        <Alert
          type="error"
          message={error}
          action={
            <Button size="small" disabled={loading} onClick={() => void load()}>
              {T.retry}
            </Button>
          }
          style={{ marginBottom: 16 }}
        />
      )}
      <List<PortalNotificationMessage>
        rowKey="id"
        loading={loading}
        dataSource={rows}
        locale={{ emptyText: error ? ' ' : T.empty }}
        pagination={
          total > pageSize
            ? { current: page, pageSize, total, onChange: setPage }
            : false
        }
        renderItem={(row) => {
          const isUnread = row.readAt == null;
          return (
            <List.Item
              data-testid={`notification-${row.id}`}
              data-unread={isUnread ? 'true' : 'false'}
              className={isUnread ? 'notification-item unread' : 'notification-item'}
              actions={
                isUnread
                  ? [
                      <Button
                        key="read"
                        type="link"
                        size="small"
                        onClick={() => void onMarkRead(row.id)}
                      >
                        {T.markRead}
                      </Button>,
                    ]
                  : []
              }
            >
              <List.Item.Meta
                avatar={
                  <Badge dot={isUnread}>
                    <Avatar icon={<BellOutlined />} />
                  </Badge>
                }
                title={
                  <Space>
                    {isUnread && <Tag color="red">{T.unreadTag}</Tag>}
                    <Typography.Text strong={isUnread}>
                      {row.subject ?? row.templateCode ?? row.messageNo ?? '-'}
                    </Typography.Text>
                  </Space>
                }
                description={
                  <>
                    <div>{row.content}</div>
                    <Typography.Text type="secondary">{row.createdAt}</Typography.Text>
                  </>
                }
              />
            </List.Item>
          );
        }}
      />
    </Card>
  );
}
