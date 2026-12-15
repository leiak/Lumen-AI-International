/**
 * Lumen Admin — 退货申请列表（Iteration 4.24, T5）.
 *
 * 对应后端 `GET /api/v1/reverse/requests?status=&customerId=`（4.24-T1 把强制的
 * customerId 改为可选并加了 status）。新建走 `POST /reverse/requests`，落 DRAFT。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Col, Drawer, Form, Input, InputNumber, Row, Select, Tag, Typography } from 'antd';
import { useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { reverseService } from '@/services/reverse/reverse';
import type { CreateRequestPayload, ReturnRequestView } from '@/services/reverse/reverse';

export const RETURN_TYPE_LABEL: Record<string, string> = {
  QUALITY: '质量问题',
  WRONG_ITEM: '错发漏发',
  DAMAGE: '运输破损',
  CUSTOMER: '客户原因',
  OTHER: '其他',
};

export const REQUEST_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_APPROVAL: { text: '待审批', color: 'processing' },
  APPROVED: { text: '已通过', color: 'green' },
  REJECTED: { text: '已驳回', color: 'red' },
  EXECUTING: { text: '执行中', color: 'blue' },
  RECEIVED: { text: '已收货', color: 'gold' },
  INSPECTING: { text: '质检中', color: 'orange' },
  PROCESSED: { text: '已处置', color: 'green' },
  REFUNDED: { text: '已退费', color: 'green' },
  CLOSED: { text: '已关闭', color: 'default' },
};

export default function ReverseListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [open, setOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<CreateRequestPayload>();

  const columns: ProColumns<ReturnRequestView>[] = [
    { title: '退货单号', dataIndex: 'returnNo', width: 180, hideInSearch: true },
    { title: '客户 ID', dataIndex: 'customerId', width: 100, valueType: 'digit' },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, hideInSearch: true },
    {
      title: '退货类型',
      dataIndex: 'returnType',
      width: 120,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(RETURN_TYPE_LABEL).map(([value, label]) => ({ value, label })),
      },
      render: (_, r) => RETURN_TYPE_LABEL[r.returnType ?? ''] ?? (r.returnType ?? '—'),
    },
    { title: '退货数量', dataIndex: 'returnQty', width: 110, hideInSearch: true, align: 'right' },
    {
      title: '状态',
      dataIndex: 'requestStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(REQUEST_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m = REQUEST_STATUS_LABEL[r.requestStatus ?? ''] ?? {
          text: r.requestStatus ?? '—',
          color: 'default',
        };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '审批时间',
      dataIndex: 'decisionAt',
      width: 180,
      hideInSearch: true,
      render: (_, r) => r.decisionAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => [
        <Typography.Link key="detail" onClick={() => nav(`/reverse/requests/${row.id}`)}>
          详情
        </Typography.Link>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await reverseService.createRequest(values);
      message.success('退货申请已创建');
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
      <ProTable<ReturnRequestView>
        headerTitle="退货申请列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const rows = await reverseService.listRequests({
            status: params.requestStatus as string | undefined,
            customerId:
              params.customerId === undefined || params.customerId === ''
                ? undefined
                : Number(params.customerId),
          });
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() =>
          access.canRead('reverse:request')
            ? [
                <Button key="create" type="primary" onClick={() => setOpen(true)}>
                  新建退货申请
                </Button>,
              ]
            : []
        }
      />

      <Drawer
        title="新建退货申请"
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
        <Form
          form={form}
          name="reverseCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ returnType: 'QUALITY' }}
        >
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item
                name="customerId"
                label="关联客户"
                rules={[{ required: true, message: '请填写客户 ID' }]}
              >
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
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
              <Form.Item name="returnType" label="退货类型" rules={[{ required: true }]}>
                <Select
                  options={Object.entries(RETURN_TYPE_LABEL).map(([value, label]) => ({
                    value,
                    label,
                  }))}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="returnQty" label="退货数量">
                <InputNumber min={0} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={24}>
              <Form.Item name="reason" label="退货原因">
                <Input.TextArea rows={3} />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="reasonCode" label="原因代码">
                <Input />
              </Form.Item>
            </Col>
          </Row>
        </Form>
      </Drawer>
    </>
  );
}
