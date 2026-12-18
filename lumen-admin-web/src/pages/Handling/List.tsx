/**
 * Lumen Admin — 转运任务列表（Iteration 4.24, T4）.
 *
 * 对应后端 `GET /api/v1/handling/tasks?status=&orderId=`（4.24-T1 补口）。
 * 新建走 `POST /handling/tasks`，后端注解 `handling:create`，落 TS PENDING。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Col, Drawer, Form, Input, InputNumber, Row, Select, Tag, Typography } from 'antd';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { handlingService } from '@/services/handling/handling';
import type { TaskCreatePayload, TaskView } from '@/services/handling/handling';

export const TS_MODE_LABEL: Record<string, string> = {
  TRUCK: '公路',
  RAIL: '铁路',
  AIR: '空运',
  SEA: '海运',
};

export const TS_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待到位', color: 'default' },
  ARRIVED: { text: '已到位', color: 'processing' },
  LOADING: { text: '装卸中', color: 'blue' },
  TRANSFERRED: { text: '已换装', color: 'gold' },
  DEPARTED: { text: '已离场', color: 'green' },
  EXCEPTION: { text: '异常', color: 'red' },
};

export default function HandlingListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  // 4.38 深链预填：订单详情「查看运输段/转运任务」带 ?orderId=，只认正整数，非法值忽略。
  const [searchParams] = useSearchParams();
  const rawDeepLinkOrderId = searchParams.get('orderId');
  const deepLinkOrderId =
    rawDeepLinkOrderId && /^[1-9]\d*$/.test(rawDeepLinkOrderId)
      ? Number(rawDeepLinkOrderId)
      : undefined;

  const [open, setOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<{ status?: string; orderId?: number }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.32）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await handlingService.exportTasks(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `转运任务.${format}`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      message.success('已开始下载');
    } catch {
      /* 拦截器已提示 */
    } finally {
      setExporting(null);
    }
  };
  const [form] = Form.useForm<TaskCreatePayload>();

  const columns: ProColumns<TaskView>[] = [
    { title: '任务号', dataIndex: 'taskNo', width: 180, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, valueType: 'digit', initialValue: deepLinkOrderId },
    {
      title: '转运方式',
      dataIndex: 'tsMode',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(TS_MODE_LABEL).map(([value, label]) => ({ value, label })),
      },
      render: (_, r) => TS_MODE_LABEL[r.tsMode ?? ''] ?? (r.tsMode ?? '—'),
    },
    { title: '枢纽 ID', dataIndex: 'transitHubId', width: 100, hideInSearch: true },
    {
      title: '状态',
      dataIndex: 'tsStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(TS_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m = TS_STATUS_LABEL[r.tsStatus ?? ''] ?? {
          text: r.tsStatus ?? '—',
          color: 'default',
        };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '计划时间',
      dataIndex: 'plannedAt',
      width: 180,
      hideInSearch: true,
      render: (_, r) => r.plannedAt ?? '—',
    },
    {
      title: '实际时间',
      dataIndex: 'actualAt',
      width: 180,
      hideInSearch: true,
      render: (_, r) => r.actualAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => [
        <Typography.Link key="detail" onClick={() => nav(`/handling/tasks/${row.id}`)}>
          详情
        </Typography.Link>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await handlingService.createTask(values);
      message.success('转运任务已创建');
      setOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <ProTable<TaskView>
        headerTitle="转运任务列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const query = {
            status: params.tsStatus as string | undefined,
            orderId:
              params.orderId === undefined || params.orderId === ''
                ? undefined
                : Number(params.orderId),
          };
          setCurrentQuery(query);
          const rows = await handlingService.listTasks(query);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('handling:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('handling:create')) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setOpen(true)}>
                新建转运任务
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建转运任务"
        width={520}
        open={open}
        onClose={() => setOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submit()}>
            保存
          </Button>
        }
      >
        {/* 标签避开 ProTable 搜索列同名；Form name 避免 id 冲突（4.21/4.22 老坑）。 */}
        <Form
          form={form}
          name="handlingTaskCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ tsMode: 'TRUCK' }}
        >
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item
                name="orderId"
                label="关联委托单"
                rules={[{ required: true, message: '请填写委托单 ID' }]}
              >
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="tsMode" label="转运方式" rules={[{ required: true }]}>
                <Select
                  options={Object.entries(TS_MODE_LABEL).map(([value, label]) => ({
                    value,
                    label,
                  }))}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="fromSegmentId" label="起始段 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="toSegmentId" label="目标段 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="transitHubId" label="中转枢纽 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="plannedAt" label="计划时间（ISO）">
                <Input />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Drawer>
    </>
  );
}
