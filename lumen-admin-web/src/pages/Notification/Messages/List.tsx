/**
 * Lumen Admin — 通知消息记录列表（Iteration 4.57）.
 *
 * 对应后端 `/api/v1/notification/messages`（GET 分页 / GET {id} 详情 / POST {id}/retry）：
 * 一个渠道一条消息记录，状态机 PENDING/SENDING/SENT/RETRYING/DEAD/SKIPPED；
 * 仅 RETRYING/DEAD 可手工重试。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Descriptions, Drawer, Result, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { NOTIFICATION_PERMS, notificationService } from '@/services/notification/notification';
import type { NotificationMessage } from '@/services/notification/notification';

export const CHANNEL_ENUM: Record<string, { text: string }> = {
  EMAIL: { text: '邮件' },
  SMS: { text: '短信' },
  IM: { text: '即时通讯' },
  IN_APP: { text: '站内信' },
};

export const MESSAGE_STATUS_ENUM: Record<
  string,
  { text: string; color: string }
> = {
  PENDING: { text: '待发送', color: 'default' },
  SENDING: { text: '发送中', color: 'processing' },
  SENT: { text: '已发送', color: 'success' },
  RETRYING: { text: '重试中', color: 'warning' },
  DEAD: { text: '死信', color: 'error' },
  SKIPPED: { text: '已跳过', color: 'default' },
};

const RETRYABLE = new Set(['RETRYING', 'DEAD']);

export default function NotificationMessagesPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();
  const [detail, setDetail] = useState<NotificationMessage | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);

  if (!access.canRead(NOTIFICATION_PERMS.messageList)) {
    return (
      <Result
        status="403"
        title="无权访问"
        subTitle={`当前账号缺少 ${NOTIFICATION_PERMS.messageList} 权限`}
      />
    );
  }

  const handleDetail = async (id: number) => {
    setDetailLoading(true);
    try {
      const d = await notificationService.messageDetail(id);
      setDetail(d);
    } catch {
      /* 拦截器已提示 */
    } finally {
      setDetailLoading(false);
    }
  };

  const handleRetry = async (id: number) => {
    try {
      await notificationService.retryMessage(id);
      message.success('已重新发送');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const columns: ProColumns<NotificationMessage>[] = [
    { title: '消息编号', dataIndex: 'messageNo', width: 200, hideInSearch: true },
    { title: '模板', dataIndex: 'templateCode', width: 170 },
    {
      title: '渠道',
      dataIndex: 'channel',
      width: 100,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(CHANNEL_ENUM).map(([value, v]) => ({ value, label: v.text })),
      },
      render: (_, row) => <Tag>{CHANNEL_ENUM[row.channel]?.text ?? row.channel}</Tag>,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(MESSAGE_STATUS_ENUM).map(([value, v]) => ({
          value,
          label: v.text,
        })),
      },
      render: (_, row) => {
        const st = MESSAGE_STATUS_ENUM[row.status];
        return <Tag color={st?.color ?? 'default'}>{st?.text ?? row.status}</Tag>;
      },
    },
    { title: '接收地址', dataIndex: 'receiverAddr', width: 220, ellipsis: true, hideInSearch: true },
    {
      title: '重试',
      key: 'retry',
      width: 90,
      hideInSearch: true,
      render: (_, row) => `${row.retryCount ?? 0}/${row.maxRetry ?? 0}`,
    },
    {
      title: '创建时间',
      dataIndex: 'createdAt',
      width: 180,
      valueType: 'dateTime',
      hideInSearch: true,
    },
    {
      title: '操作',
      valueType: 'option',
      width: 160,
      render: (_, record) => {
        const actions = [];
        if (access.canRead(NOTIFICATION_PERMS.messageView)) {
          actions.push(
            <Button
              key="detail"
              type="link"
              size="small"
              onClick={() => void handleDetail(record.id)}
            >
              详情
            </Button>,
          );
        }
        if (access.canRead(NOTIFICATION_PERMS.messageRetry) && RETRYABLE.has(record.status)) {
          actions.push(
            <Button
              key="retry"
              type="link"
              size="small"
              onClick={() => void handleRetry(record.id)}
            >
              重试
            </Button>,
          );
        }
        return actions;
      },
    },
  ];

  return (
    <>
      <ProTable<NotificationMessage>
        headerTitle="通知消息记录"
        actionRef={actionRef as never}
        rowKey="id"
        columns={[
          ...columns,
          { title: '关键字', dataIndex: 'keyword', hideInTable: true },
        ]}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await notificationService.messagePage({
            pageNum: params.current,
            pageSize: params.pageSize,
            status: (params.status as string | undefined) || undefined,
            channel: (params.channel as string | undefined) || undefined,
            templateCode: (params.templateCode as string | undefined) || undefined,
            keyword: (params.keyword as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      />

      <Drawer
        title={`消息详情 — ${detail?.messageNo ?? ''}`}
        width={640}
        open={detail !== null || detailLoading}
        onClose={() => setDetail(null)}
      >
        {detail && (
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="消息编号">{detail.messageNo}</Descriptions.Item>
            <Descriptions.Item label="模板">{detail.templateCode}</Descriptions.Item>
            <Descriptions.Item label="渠道">
              {CHANNEL_ENUM[detail.channel]?.text ?? detail.channel}
            </Descriptions.Item>
            <Descriptions.Item label="语言">{detail.locale ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="状态">
              {MESSAGE_STATUS_ENUM[detail.status]?.text ?? detail.status}
            </Descriptions.Item>
            <Descriptions.Item label="接收地址">{detail.receiverAddr}</Descriptions.Item>
            <Descriptions.Item label="主题">{detail.subject ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="内容">{detail.content ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="重试次数">
              {`${detail.retryCount ?? 0}/${detail.maxRetry ?? 0}`}
            </Descriptions.Item>
            <Descriptions.Item label="最近错误">{detail.lastError ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="去重键">{detail.dedupKey ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="发送时间">{detail.sentAt ?? '-'}</Descriptions.Item>
            <Descriptions.Item label="下次重试">{detail.nextRetryAt ?? '-'}</Descriptions.Item>
          </Descriptions>
        )}
      </Drawer>
    </>
  );
}
