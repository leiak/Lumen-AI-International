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
import { useNavigate } from 'react-router-dom';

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

  const [open, setOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<SegmentCreatePayload>();

  const columns: ProColumns<SegmentView>[] = [
    { title: '段号', dataIndex: 'segmentNoLabel', width: 180, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, valueType: 'digit' },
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
          const rows = await segmentService.list({
            status: params.segmentStatus as string | undefined,
            orderId:
              params.orderId === undefined || params.orderId === ''
                ? undefined
                : Number(params.orderId),
            mode: params.segmentMode as string | undefined,
          });
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() =>
          access.canRead('segment:create')
            ? [
                <Button key="create" type="primary" onClick={() => setOpen(true)}>
                  新建运输段
                </Button>,
              ]
            : []
        }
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
