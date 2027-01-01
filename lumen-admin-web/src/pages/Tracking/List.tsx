/**
 * Lumen Admin — 跟踪事件列表（Iteration 4.23, T3）.
 *
 * 对应后端 `GET /api/v1/tracking/events`（4.23-T1 补的列表端点）。
 * 4.62 起支持 `tracking:ingest` 权限的「手工入站」补录（POST /tracking/events，
 * `sourceType=MANUAL`，`requestId` 幂等）：承运人网关不可用/线下节点漏推时的兜底入口。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, DatePicker, Form, Input, InputNumber, Modal, Select, Tag, Typography } from 'antd';
import dayjs from 'dayjs';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { TRACKING_RAW_TYPE_OPTIONS, trackingService } from '@/services/tracking/tracking';
import type { TrackingEventView, TrackingIngestPayload } from '@/services/tracking/tracking';

const PIPELINE_LABEL: Record<string, { text: string; color: string }> = {
  RAW: { text: '原始', color: 'default' },
  NORMALIZED: { text: '已清洗', color: 'processing' },
  PUBLISHED: { text: '已发布', color: 'green' },
  DISCARDED: { text: '已丢弃', color: 'red' },
  ANOMALOUS: { text: '异常', color: 'volcano' },
};

const DISCARD_REASON_LABEL: Record<string, string> = {
  UNRECOGNIZED_TYPE: '类型未识别',
  DUPLICATE_WITHIN_TOLERANCE: '容差内重复',
};

function pipelineTag(status?: string) {
  const m = PIPELINE_LABEL[status ?? ''] ?? { text: status ?? '—', color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

/** 4.62 手工入站幂等键：优先 crypto.randomUUID，jsdom/老环境回退时间戳+随机串. */
function newRequestId(): string {
  const c = (globalThis as { crypto?: { randomUUID?: () => string } }).crypto;
  if (c && typeof c.randomUUID === 'function') return c.randomUUID();
  return `manual-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

export default function TrackingListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<{ orderId?: number; pipelineStatus?: string }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);
  // 4.62 手工入站弹窗
  const [ingestOpen, setIngestOpen] = useState(false);
  const [ingesting, setIngesting] = useState(false);
  const [requestId, setRequestId] = useState('');
  const [ingestForm] = Form.useForm();

  const openIngest = () => {
    ingestForm.resetFields();
    setRequestId(newRequestId());
    ingestForm.setFieldsValue({ rawType: 'IN_TRANSIT', eventTime: dayjs() });
    setIngestOpen(true);
  };

  const submitIngest = async () => {
    const values = await ingestForm.validateFields();
    const payload: TrackingIngestPayload = {
      requestId: requestId || newRequestId(),
      sourceType: 'MANUAL',
      orderId: Number(values.orderId),
      rawType: String(values.rawType),
      eventTime: dayjs(values.eventTime).format('YYYY-MM-DDTHH:mm:ss'),
      ...(values.description ? { description: String(values.description) } : {}),
      ...(values.containerNo ? { containerNo: String(values.containerNo) } : {}),
      ...(values.bookingId === undefined || values.bookingId === null
        ? {}
        : { bookingId: Number(values.bookingId) }),
    };
    setIngesting(true);
    try {
      await trackingService.ingestEvent(payload);
      message.success('事件已入站');
      setIngestOpen(false);
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setIngesting(false);
    }
  };

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.34）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await trackingService.exportEvents(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `跟踪事件.${format}`;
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

  const columns: ProColumns<TrackingEventView>[] = [
    { title: '事件号', dataIndex: 'eventNo', width: 190, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 120, valueType: 'digit' },
    {
      title: '原始类型 → 规范类型',
      dataIndex: 'rawType',
      width: 200,
      hideInSearch: true,
      render: (_, r) => `${r.rawType ?? '—'} → ${r.eventType ?? '—'}`,
    },
    {
      title: '事件时间',
      dataIndex: 'eventTime',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.eventTime ?? '—',
    },
    {
      title: '管道状态',
      dataIndex: 'pipelineStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(PIPELINE_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => pipelineTag(r.pipelineStatus),
    },
    {
      title: '里程碑',
      dataIndex: 'mileCode',
      width: 100,
      hideInSearch: true,
      render: (_, r) => r.mileCode ?? '—',
    },
    {
      title: '描述',
      dataIndex: 'description',
      ellipsis: true,
      hideInSearch: true,
      render: (_, r) => r.description ?? '—',
    },
    {
      title: '丢弃原因',
      dataIndex: 'discardedReason',
      width: 130,
      hideInSearch: true,
      render: (_, r) =>
        r.discardedReason ? (
          <Typography.Text type="danger">
            {DISCARD_REASON_LABEL[r.discardedReason] ?? r.discardedReason}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) =>
        row.orderId ? [
          <Typography.Link
            key="timeline"
            onClick={() => nav(`/tracking/timeline?orderId=${row.orderId}`)}
          >
            时间线
          </Typography.Link>,
        ] : [],
    },
  ];

  return (
    <>
      <ProTable<TrackingEventView>
      headerTitle="跟踪事件"
      actionRef={actionRef as never}
      rowKey="id"
      columns={columns}
      search={{ labelWidth: 'auto' }}
      request={async (params) => {
        // 列 dataIndex 是 pipelineStatus，后端 query 参数同名。
        const query = {
          orderId: params.orderId ? Number(params.orderId) : undefined,
          pipelineStatus: params.pipelineStatus as string | undefined,
        };
        setCurrentQuery(query);
        const rows = await trackingService.listEvents(query);
        return { data: rows ?? [], total: rows?.length ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      toolBarRender={() => {
        const tools: ReactNode[] = [];
        if (access.canRead('tracking:ingest')) {
          tools.push(
            <Button key="ingest" type="primary" onClick={openIngest}>
              手工入站
            </Button>,
          );
        }
        if (access.canRead('tracking:view')) {
          tools.push(
            <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
              导出 Excel
            </Button>,
            <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
              导出 PDF
            </Button>,
          );
        }
        return tools;
      }}
      />
      <Modal
        title="手工入站事件"
        open={ingestOpen}
        onCancel={() => setIngestOpen(false)}
        onOk={() => void submitIngest()}
        confirmLoading={ingesting}
        destroyOnClose
      >
        <Form form={ingestForm} name="trackingManualIngest" layout="vertical" preserve={false}>
          <Form.Item
            name="orderId"
            label="关联委托单 ID"
            rules={[{ required: true, message: '请填写委托单 ID' }]}
          >
            <InputNumber min={1} style={{ width: 220 }} />
          </Form.Item>
          <Form.Item
            name="rawType"
            label="事件类型"
            rules={[{ required: true, message: '请选择事件类型' }]}
          >
            <Select options={TRACKING_RAW_TYPE_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="eventTime"
            label="事件时间"
            rules={[{ required: true, message: '请选择事件时间' }]}
          >
            <DatePicker showTime style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="description" label="描述">
            <Input.TextArea rows={2} />
          </Form.Item>
          <Form.Item name="containerNo" label="柜号">
            <Input />
          </Form.Item>
          <Form.Item name="bookingId" label="关联订舱 ID">
            <InputNumber min={1} style={{ width: 220 }} />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
