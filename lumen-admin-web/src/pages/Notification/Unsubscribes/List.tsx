/**
 * Lumen Admin — 通知退订管理列表（Iteration 4.57）.
 *
 * 对应后端 `/api/v1/notification/unsubscribes`（GET 分页 / DELETE {id} 恢复）：
 * 退订按 (channel, receiver_addr) 记录；恢复订阅 = 物理删除记录，后续触发重新送达。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Popconfirm, Result, Tag } from 'antd';
import { useRef } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { NOTIFICATION_PERMS, notificationService } from '@/services/notification/notification';
import type { NotificationUnsubscribe } from '@/services/notification/notification';

const UNSUB_CHANNEL_ENUM: Record<string, { text: string }> = {
  EMAIL: { text: '邮件' },
  SMS: { text: '短信' },
};

export default function NotificationUnsubscribesPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  if (!access.canRead(NOTIFICATION_PERMS.unsubscribeList)) {
    return (
      <Result
        status="403"
        title="无权访问"
        subTitle={`当前账号缺少 ${NOTIFICATION_PERMS.unsubscribeList} 权限`}
      />
    );
  }

  const handleRestore = async (id: number) => {
    try {
      await notificationService.restoreUnsubscribe(id);
      message.success('已恢复订阅');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const columns: ProColumns<NotificationUnsubscribe>[] = [
    {
      title: '渠道',
      dataIndex: 'channel',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(UNSUB_CHANNEL_ENUM).map(([value, v]) => ({
          value,
          label: v.text,
        })),
      },
      render: (_, row) => <Tag>{UNSUB_CHANNEL_ENUM[row.channel]?.text ?? row.channel}</Tag>,
    },
    { title: '退订地址', dataIndex: 'receiverAddr', width: 250, ellipsis: true, hideInSearch: true },
    { title: '退订原因', dataIndex: 'reason', width: 240, ellipsis: true, hideInSearch: true },
    {
      title: '退订时间',
      dataIndex: 'createdAt',
      width: 180,
      valueType: 'dateTime',
      hideInSearch: true,
    },
    {
      title: '操作',
      valueType: 'option',
      width: 140,
      render: (_, record) =>
        access.canRead(NOTIFICATION_PERMS.unsubscribeManage) ? [
          <Popconfirm
            key="restore"
            title="确认恢复该地址的订阅?"
            okText="恢复"
            cancelText="取消"
            onConfirm={() => void handleRestore(record.id)}
          >
            <Button type="link" size="small">
              恢复订阅
            </Button>
          </Popconfirm>,
        ] : [],
    },
  ];

  return (
    <ProTable<NotificationUnsubscribe>
      headerTitle="通知退订管理"
      actionRef={actionRef as never}
      rowKey="id"
      columns={[
        ...columns,
        { title: '关键字', dataIndex: 'keyword', hideInTable: true },
      ]}
      search={{ labelWidth: 'auto' }}
      request={async (params) => {
        const res = await notificationService.unsubscribePage({
          pageNum: params.current,
          pageSize: params.pageSize,
          channel: (params.channel as string | undefined) || undefined,
          keyword: (params.keyword as string | undefined) || undefined,
        });
        return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
    />
  );
}
