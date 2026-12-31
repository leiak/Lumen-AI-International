/**
 * 订舱详情 — 集装箱节点页签 (Iteration 4.59).
 *
 * 列表：`GET /bookings/{bookingId}/containers`（`container:view`）。
 * 登记：`POST /bookings/{bookingId}/containers`（`container:create`，containerNo 必填；blId 可空）。
 * 节点：`POST /containers/{id}/transition`（`container:transition`）——
 *   按当前状态给「下一节点」按钮（CONTAINER_NEXT_ACTION），非 EXCEPTION 状态给「异常」（理由必填）。
 *   进港（gate_in）后端要求关联提单已 CONFIRMED，失败由拦截器提示。
 */

import { App, Button, Form, Input, InputNumber, Modal, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import {
  CONTAINER_NEXT_ACTION,
  CONTAINER_STATUS_LABEL,
  blService,
  containerService,
} from '@/services/booking/document';
import type { BlView, ContainerView, CreateContainerPayload } from '@/services/booking/document';

interface Props {
  bookingId: number;
}

interface ContainerFormValues {
  containerNo: string;
  blId?: number;
  containerTypeCode?: string;
  sealNo?: string;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  etd?: string;
  eta?: string;
}

export default function ContainerTab({ bookingId }: Props) {
  const access = useAccess();
  const { message } = App.useApp();

  const [rows, setRows] = useState<ContainerView[]>([]);
  const [bls, setBls] = useState<BlView[]>([]);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [exceptionRow, setExceptionRow] = useState<ContainerView | null>(null);
  const [createForm] = Form.useForm<ContainerFormValues>();
  const [exceptionForm] = Form.useForm<{ reason?: string }>();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setRows(await containerService.listByBooking(bookingId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [bookingId]);

  const loadBls = useCallback(async () => {
    if (!access.canRead('bl:view')) return;
    try {
      setBls(await blService.listByBooking(bookingId));
    } catch {
      /* 拦截器已提示 */
    }
  }, [bookingId, access]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    void loadBls();
  }, [loadBls]);

  const doCreate = async (values: ContainerFormValues) => {
    const payload: CreateContainerPayload = {
      containerNo: String(values.containerNo).trim(),
      blId: values.blId,
      containerTypeCode: values.containerTypeCode,
      sealNo: values.sealNo,
      carrierId: values.carrierId,
      vesselName: values.vesselName,
      voyageNo: values.voyageNo,
      etd: values.etd,
      eta: values.eta,
    };
    setBusy(true);
    try {
      await containerService.create(bookingId, payload);
      message.success('集装箱已登记');
      setCreateOpen(false);
      createForm.resetFields();
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const transition = async (row: ContainerView, action: string, reason?: string) => {
    setBusy(true);
    try {
      await containerService.transition(row.id, action, reason);
      message.success(action === 'exception' ? '已标记异常' : '节点已推进');
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const doException = async (values: { reason?: string }) => {
    if (!exceptionRow) return;
    await transition(exceptionRow, 'exception', String(values.reason ?? ''));
    setExceptionRow(null);
    exceptionForm.resetFields();
  };

  const renderActions = (row: ContainerView) => {
    if (!access.canRead('container:transition')) return '—';
    const s = row.currentStatus;
    const next = CONTAINER_NEXT_ACTION[s];
    const btns: React.ReactNode[] = [];
    if (next) {
      btns.push(
        <Button key="next" type="link" size="small" onClick={() => void transition(row, next.action)}>
          {next.label}
        </Button>,
      );
    }
    if (s !== 'EXCEPTION' && s !== 'SIGNED') {
      btns.push(
        <Button key="exception" type="link" size="small" danger onClick={() => setExceptionRow(row)}>
          异常
        </Button>,
      );
    }
    return btns.length ? (
      <Space size={0} wrap>
        {btns}
      </Space>
    ) : (
      '—'
    );
  };

  const columns: ColumnsType<ContainerView> = [
    { title: '柜号', dataIndex: 'containerNo', width: 140 },
    { title: '箱型', dataIndex: 'containerTypeCode', width: 80, render: (v) => v ?? '—' },
    { title: '封号', dataIndex: 'sealNo', width: 100, render: (v) => v ?? '—' },
    {
      title: '状态',
      dataIndex: 'currentStatus',
      width: 110,
      render: (v: string) => {
        const meta = CONTAINER_STATUS_LABEL[v] ?? { text: v, color: 'default' };
        return <Tag color={meta.color}>{meta.text}</Tag>;
      },
    },
    {
      title: '关联提单',
      dataIndex: 'blId',
      width: 150,
      render: (v?: number) => {
        if (v == null) return '—';
        const bl = bls.find((b) => b.id === v);
        return bl ? bl.blNo : `#${v}`;
      },
    },
    { title: '船名', dataIndex: 'vesselName', width: 120, render: (v) => v ?? '—' },
    { title: '航次', dataIndex: 'voyageNo', width: 90, render: (v) => v ?? '—' },
    { title: 'ETD', dataIndex: 'etd', width: 110, render: (v) => v ?? '—' },
    { title: 'ETA', dataIndex: 'eta', width: 110, render: (v) => v ?? '—' },
    {
      title: '操作',
      key: 'actions',
      width: 180,
      render: (_, row) => renderActions(row),
    },
  ];

  return (
    <div>
      <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
        <span style={{ color: 'rgba(0,0,0,0.45)', fontSize: 13 }}>
          共 {rows.length} 个集装箱（进港前需关联已确认的提单）
        </span>
        {access.canRead('container:create') && (
          <Button type="primary" onClick={() => setCreateOpen(true)}>
            登记集装箱
          </Button>
        )}
      </div>

      <Table<ContainerView>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={false}
        locale={{ emptyText: '暂无集装箱' }}
      />

      <Modal
        title="登记集装箱"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => createForm.submit()}
        confirmLoading={busy}
        destroyOnClose
        width={640}
      >
        <Form
          form={createForm}
          name="containerCreate"
          layout="vertical"
          preserve={false}
          onFinish={(values) => void doCreate(values)}
        >
          <Space wrap>
            <Form.Item
              name="containerNo"
              label="柜号"
              rules={[{ required: true, message: '请填写柜号' }]}
            >
              <Input style={{ width: 180 }} placeholder="MSKU1234567" />
            </Form.Item>
            <Form.Item name="containerTypeCode" label="箱型">
              <Input style={{ width: 100 }} placeholder="40HC" />
            </Form.Item>
            <Form.Item name="sealNo" label="封号">
              <Input style={{ width: 120 }} />
            </Form.Item>
            <Form.Item name="blId" label="关联提单">
              <Select
                style={{ width: 200 }}
                allowClear
                placeholder="可空"
                options={bls.map((b) => ({ value: b.id, label: b.blNo }))}
              />
            </Form.Item>
          </Space>
          <Space wrap>
            <Form.Item name="carrierId" label="承运人 ID">
              <InputNumber min={0} style={{ width: 120 }} />
            </Form.Item>
            <Form.Item name="vesselName" label="船名">
              <Input style={{ width: 160 }} />
            </Form.Item>
            <Form.Item name="voyageNo" label="航次">
              <Input style={{ width: 100 }} />
            </Form.Item>
            <Form.Item name="etd" label="ETD（YYYY-MM-DD）">
              <Input style={{ width: 150 }} placeholder="2026-12-25" />
            </Form.Item>
            <Form.Item name="eta" label="ETA（YYYY-MM-DD）">
              <Input style={{ width: 150 }} placeholder="2027-01-08" />
            </Form.Item>
          </Space>
        </Form>
      </Modal>

      <Modal
        title="集装箱异常"
        open={exceptionRow !== null}
        onCancel={() => setExceptionRow(null)}
        onOk={() => exceptionForm.submit()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form
          form={exceptionForm}
          name="containerException"
          layout="vertical"
          preserve={false}
          onFinish={(values) => void doException(values)}
        >
          <Form.Item
            name="reason"
            label="异常原因"
            rules={[{ required: true, message: '请填写异常原因' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
