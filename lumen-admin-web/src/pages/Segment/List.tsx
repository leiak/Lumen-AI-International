/**
 * Lumen Admin — 多式联运段列表（Iteration 4.24, T3）.
 *
 * 对应后端 `GET /api/v1/segments?status=&orderId=&mode=`（4.24-T1 补口）。
 * 新建走 `POST /segments`，后端注解 `segment:create`，落 PENDING。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Col, Drawer, Form, Input, InputNumber, Row, Select, Tag, Typography } from 'antd';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { segmentService } from '@/services/segment/segment';
import type { SegmentCreatePayload, SegmentView } from '@/services/segment/segment';

/** 后端 `segmentMode` 无枚举校验，建单默认 SEA；这些是平台约定的展示值。 */
export const SEGMENT_MODE_LABEL: Record<string, string> = {
  SEA: '海运',
  AIR: '空运',
  ROAD: '公路',
  RAIL: '铁路',
  INLAND: '内河',
};

export const SEGMENT_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待提货', color: 'default' },
  PICKED: { text: '已提货', color: 'processing' },
  IN_TRANSIT: { text: '在途', color: 'blue' },
  ARRIVED: { text: '已到港', color: 'gold' },
  DELIVERED: { text: '已交付', color: 'green' },
  EXCEPTION: { text: '异常', color: 'red' },
  CANCELLED: { text: '已取消', color: 'default' },
};

export default function SegmentListPage() {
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
  const [currentQuery, setCurrentQuery] = useState<{ status?: string; orderId?: number; mode?: string }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.32）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await segmentService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `运输段.${format}`;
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
  const [form] = Form.useForm<SegmentCreatePayload>();

  const columns: ProColumns<SegmentView>[] = [
    { title: '段号', dataIndex: 'segmentNoLabel', width: 180, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, valueType: 'digit', initialValue: deepLinkOrderId },
    {
      title: '运输模式',
      dataIndex: 'segmentMode',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(SEGMENT_MODE_LABEL).map(([value, label]) => ({ value, label })),
      },
      render: (_, r) => SEGMENT_MODE_LABEL[r.segmentMode ?? ''] ?? (r.segmentMode ?? '—'),
    },
    { title: '起点 ID', dataIndex: 'originId', width: 100, hideInSearch: true },
    { title: '终点 ID', dataIndex: 'destId', width: 100, hideInSearch: true },
    { title: '承运人 ID', dataIndex: 'carrierId', width: 110, hideInSearch: true },
    { title: 'ETD', dataIndex: 'etd', width: 120, hideInSearch: true, render: (_, r) => r.etd ?? '—' },
    { title: 'ETA', dataIndex: 'eta', width: 120, hideInSearch: true, render: (_, r) => r.eta ?? '—' },
    {
      title: '状态',
      dataIndex: 'segmentStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(SEGMENT_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m = SEGMENT_STATUS_LABEL[r.segmentStatus ?? ''] ?? {
          text: r.segmentStatus ?? '—',
          color: 'default',
        };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => [
        <Typography.Link key="detail" onClick={() => nav(`/segment/segments/${row.id}`)}>
          详情
        </Typography.Link>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await segmentService.create(values);
      message.success('运输段已创建');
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
      <ProTable<SegmentView>
        headerTitle="运输段列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const query = {
            status: params.segmentStatus as string | undefined,
            orderId:
              params.orderId === undefined || params.orderId === ''
                ? undefined
                : Number(params.orderId),
            mode: params.segmentMode as string | undefined,
          };
          setCurrentQuery(query);
          const rows = await segmentService.list(query);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('segment:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('segment:create')) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setOpen(true)}>
                新建运输段
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建运输段"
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
        {/* name 前缀避免与 ProTable 搜索表单的 id 冲突；标签避开搜索列同名。 */}
        <Form
          form={form}
          name="segmentCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ segmentMode: 'SEA', segmentNo: 1 }}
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
              <Form.Item name="segmentMode" label="运输模式" rules={[{ required: true }]}>
                <Select
                  options={Object.entries(SEGMENT_MODE_LABEL).map(([value, label]) => ({
                    value,
                    label,
                  }))}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="segmentNo" label="段序号" rules={[{ required: true }]}>
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="originId" label="起点 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="destId" label="终点 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="carrierId" label="承运人 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="etd" label="ETD（YYYY-MM-DD）">
                <Input />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="eta" label="ETA（YYYY-MM-DD）">
                <Input />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Drawer>
    </>
  );
}
