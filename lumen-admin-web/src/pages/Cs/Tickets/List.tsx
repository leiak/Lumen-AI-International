/**
 * Lumen Admin — 客服工单列表（Iteration 4.61）.
 *
 * 对应后端 `/api/v1/cs/tickets`（GET 分页 / POST 新建）；行内「查看」跳详情。
 * 无 `cs:ticket:list` 403；`新建工单` 仅 `cs:ticket:create` 可见。
 */

import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Form, Input, InputNumber, Modal, Result, Select, Space, Tag } from 'antd';
import { useRef, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import {
  TICKET_PERMS,
  TICKET_PRIORITY_LABEL,
  TICKET_SOURCE_LABEL,
  TICKET_STATUS_COLOR,
  TICKET_STATUS_LABEL,
  TICKET_TYPE_LABEL,
  ticketService,
} from '@/services/cs/ticket';
import type { CreateTicketPayload, CrmTicketView } from '@/services/cs/ticket';

const toOptions = (labels: Record<string, string>) =>
  Object.entries(labels).map(([value, label]) => ({ value, label }));

const PRIORITY_COLOR: Record<string, string> = {
  LOW: 'default',
  NORMAL: 'blue',
  HIGH: 'orange',
  URGENT: 'red',
};

export default function CsTicketList() {
  const actionRef = useRef<ActionType>();
  const access = useAccess();
  const navigate = useNavigate();
  const { message } = App.useApp();
  const [form] = Form.useForm<CreateTicketPayload>();
  const [createOpen, setCreateOpen] = useState(false);
  const [creating, setCreating] = useState(false);

  if (!access.canRead(TICKET_PERMS.list)) {
    return (
      <Result
        status="403"
        title="无权访问"
        subTitle={`当前账号缺少 ${TICKET_PERMS.list} 权限`}
      />
    );
  }

  const handleCreate = async () => {
    let values: CreateTicketPayload;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    setCreating(true);
    try {
      await ticketService.create(values);
      message.success('工单已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setCreating(false);
    }
  };

  const columns: ProColumns<CrmTicketView>[] = [
    { title: '工单号', dataIndex: 'ticketNo', width: 170, hideInSearch: true },
    { title: '标题', dataIndex: 'title', width: 220, ellipsis: true, hideInSearch: true },
    { title: '关键词', dataIndex: 'keyword', hideInTable: true },
    {
      title: '类型',
      dataIndex: 'ticketType',
      width: 100,
      valueType: 'select',
      fieldProps: { options: toOptions(TICKET_TYPE_LABEL) },
      render: (_, r) => TICKET_TYPE_LABEL[r.ticketType] ?? r.ticketType,
    },
    {
      title: '优先级',
      dataIndex: 'priority',
      width: 100,
      valueType: 'select',
      fieldProps: { options: toOptions(TICKET_PRIORITY_LABEL) },
      render: (_, r) => (
        <Tag color={PRIORITY_COLOR[r.priority] ?? 'default'}>
          {TICKET_PRIORITY_LABEL[r.priority] ?? r.priority}
        </Tag>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 140,
      valueType: 'select',
      fieldProps: { options: toOptions(TICKET_STATUS_LABEL) },
      render: (_, r) => (
        <>
          <Tag color={TICKET_STATUS_COLOR[r.status] ?? 'default'}>
            {TICKET_STATUS_LABEL[r.status] ?? r.status}
          </Tag>
          {r.escalated && <Tag color="red">已升级</Tag>}
        </>
      ),
    },
    {
      title: '处理人',
      dataIndex: 'assigneeName',
      width: 120,
      hideInSearch: true,
      render: (_, r) => r.assigneeName ?? '—',
    },
    {
      title: 'SLA',
      dataIndex: 'slaResolveDeadline',
      width: 170,
      hideInSearch: true,
      render: (_, r) => {
        if (!r.slaResolveDeadline) return '—';
        const breaches: ReactNode[] = [];
        if (r.slaResponseBreached) breaches.push(<Tag color="red" key="resp">响应超时</Tag>);
        if (r.slaResolveBreached) breaches.push(<Tag color="red" key="res">解决超时</Tag>);
        return (
          <Space size={4} wrap>
            {breaches.length > 0 ? breaches : <Tag color="green">正常</Tag>}
            <span>{String(r.slaResolveDeadline).slice(0, 16).replace('T', ' ')}</span>
          </Space>
        );
      },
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
      width: 90,
      render: (_, r) => (
        <Button type="link" size="small" onClick={() => navigate(`/cs/tickets/${r.id}`)}>
          查看
        </Button>
      ),
    },
  ];

  return (
    <>
      <ProTable<CrmTicketView>
        headerTitle="服务工单"
        actionRef={actionRef}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        toolBarRender={() =>
          access.canRead(TICKET_PERMS.create)
            ? [
                <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                  新建工单
                </Button>,
              ]
            : []
        }
        request={async (params) => {
          const res = await ticketService.page({
            current: params.current,
            size: params.pageSize,
            status: params.status as string | undefined,
            priority: params.priority as string | undefined,
            ticketType: params.ticketType as string | undefined,
            keyword: params.keyword as string | undefined,
          });
          return { data: res.records, total: res.total, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      />

      <Modal
        title="新建工单"
        open={createOpen}
        onOk={() => void handleCreate()}
        onCancel={() => setCreateOpen(false)}
        confirmLoading={creating}
        destroyOnClose
      >
        <Form
          form={form}
          layout="vertical"
          initialValues={{ ticketType: 'COMPLAINT', source: 'PHONE', priority: 'NORMAL' }}
        >
          <Form.Item name="title" label="标题" rules={[{ required: true, message: '请输入标题' }]}>
            <Input maxLength={200} placeholder="如：货物破损投诉" />
          </Form.Item>
          <Form.Item name="description" label="问题描述">
            <Input.TextArea rows={3} maxLength={2000} />
          </Form.Item>
          <Form.Item name="ticketType" label="类型">
            <Select options={toOptions(TICKET_TYPE_LABEL)} />
          </Form.Item>
          <Form.Item name="source" label="来源">
            <Select options={toOptions(TICKET_SOURCE_LABEL)} />
          </Form.Item>
          <Form.Item name="priority" label="优先级">
            <Select options={toOptions(TICKET_PRIORITY_LABEL)} />
          </Form.Item>
          <Form.Item name="customerId" label="客户 ID">
            <InputNumber style={{ width: '100%' }} min={1} />
          </Form.Item>
          <Form.Item name="orderId" label="委托单 ID">
            <InputNumber style={{ width: '100%' }} min={1} />
          </Form.Item>
          <Form.Item name="exceptionId" label="异常 ID">
            <InputNumber style={{ width: '100%' }} min={1} />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
