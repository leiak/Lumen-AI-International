/**
 * 订舱详情 — 补料 SI 页签 (Iteration 4.59).
 *
 * 列表：`GET /bookings/{bookingId}/sis`（`si:view`）。
 * 新建：`POST /bookings/{bookingId}/si`（`si:create`）。
 * 行内动作按 V48 SI 状态机 + 权限：
 *   DRAFT     → 提交（si:submit，vgmMethod 必填）
 *   SUBMITTED → 确认（si:confirm，vgmCertNo 非空且 vgmWeightKg > 0）/ 驳回（si:reject，理由）
 *   CONFIRMED → 归档（si:complete）
 */

import { App, Button, Form, Input, InputNumber, Modal, Select, Space, Switch, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { SI_STATUS_LABEL, siService } from '@/services/booking/document';
import type { CreateSiPayload, SiView } from '@/services/booking/document';

interface Props {
  bookingId: number;
}

const VGM_METHOD_OPTIONS = [
  { value: 'WEIGH', label: '过磅（WEIGH）' },
  { value: 'CALCULATE', label: '计算（CALCULATE）' },
];

interface SiFormValues {
  vgmWeightKg?: number;
  vgmMethod?: string;
  vgmCertNo?: string;
  amsNo?: string;
  ensNo?: string;
  afrNo?: string;
  isrNo?: string;
  isDangerous?: boolean;
}

export default function SiTab({ bookingId }: Props) {
  const access = useAccess();
  const { message } = App.useApp();

  const [rows, setRows] = useState<SiView[]>([]);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [rejectRow, setRejectRow] = useState<SiView | null>(null);
  const [createForm] = Form.useForm<SiFormValues>();
  const [rejectForm] = Form.useForm<{ reason?: string }>();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setRows(await siService.listByBooking(bookingId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [bookingId]);

  useEffect(() => {
    void load();
  }, [load]);

  const doCreate = async (values: SiFormValues) => {
    const payload: CreateSiPayload = {
      vgmWeightKg: values.vgmWeightKg,
      vgmMethod: values.vgmMethod,
      vgmCertNo: values.vgmCertNo,
      amsNo: values.amsNo,
      ensNo: values.ensNo,
      afrNo: values.afrNo,
      isrNo: values.isrNo,
      isDangerous: Boolean(values.isDangerous),
    };
    setBusy(true);
    try {
      await siService.create(bookingId, payload);
      message.success('补料草稿已创建');
      setCreateOpen(false);
      createForm.resetFields();
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const doReject = async (values: { reason?: string }) => {
    if (!rejectRow) return;
    setBusy(true);
    try {
      await siService.reject(rejectRow.id, String(values.reason ?? ''));
      message.success('补料已驳回');
      setRejectRow(null);
      rejectForm.resetFields();
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const quickAction = async (row: SiView, kind: 'SUBMIT' | 'CONFIRM' | 'COMPLETE') => {
    setBusy(true);
    try {
      if (kind === 'SUBMIT') {
        await siService.submit(row.id);
        message.success('补料已提交');
      } else if (kind === 'CONFIRM') {
        await siService.confirm(row.id);
        message.success('补料已确认');
      } else {
        await siService.complete(row.id);
        message.success('补料已归档');
      }
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const renderActions = (row: SiView) => {
    const s = row.siStatus;
    const btns: React.ReactNode[] = [];
    if (s === 'DRAFT' && access.canRead('si:submit')) {
      btns.push(
        <Button key="submit" type="link" size="small" onClick={() => void quickAction(row, 'SUBMIT')}>
          提交补料
        </Button>,
      );
    }
    if (s === 'SUBMITTED' && access.canRead('si:confirm')) {
      btns.push(
        <Button key="confirm" type="link" size="small" onClick={() => void quickAction(row, 'CONFIRM')}>
          确认补料
        </Button>,
      );
    }
    if (s === 'SUBMITTED' && access.canRead('si:reject')) {
      btns.push(
        <Button key="reject" type="link" size="small" danger onClick={() => setRejectRow(row)}>
          驳回补料
        </Button>,
      );
    }
    if (s === 'CONFIRMED' && access.canRead('si:complete')) {
      btns.push(
        <Button key="complete" type="link" size="small" onClick={() => void quickAction(row, 'COMPLETE')}>
          归档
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

  const columns: ColumnsType<SiView> = [
    { title: '补料号', dataIndex: 'siNo', width: 170 },
    {
      title: '状态',
      dataIndex: 'siStatus',
      width: 100,
      render: (v: string) => {
        const meta = SI_STATUS_LABEL[v] ?? { text: v, color: 'default' };
        return <Tag color={meta.color}>{meta.text}</Tag>;
      },
    },
    { title: 'VGM 重量(KG)', dataIndex: 'vgmWeightKg', width: 120, render: (v) => v ?? '—' },
    {
      title: 'VGM 方法',
      dataIndex: 'vgmMethod',
      width: 110,
      render: (v) => VGM_METHOD_OPTIONS.find((o) => o.value === v)?.label ?? v ?? '—',
    },
    { title: 'VGM 证书号', dataIndex: 'vgmCertNo', width: 130, render: (v) => v ?? '—' },
    {
      title: '危险品',
      dataIndex: 'isDangerous',
      width: 80,
      render: (v) => (v ? <Tag color="red">是</Tag> : '否'),
    },
    { title: '驳回原因', dataIndex: 'rejectReason', render: (v) => v ?? '—' },
    {
      title: '操作',
      key: 'actions',
      width: 200,
      render: (_, row) => renderActions(row),
    },
  ];

  return (
    <div>
      <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
        <span style={{ color: 'rgba(0,0,0,0.45)', fontSize: 13 }}>
          共 {rows.length} 份补料（提单提交复核前需存在已确认的补料）
        </span>
        {access.canRead('si:create') && (
          <Button type="primary" onClick={() => setCreateOpen(true)}>
            新建补料
          </Button>
        )}
      </div>

      <Table<SiView>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={false}
        locale={{ emptyText: '暂无补料' }}
      />

      <Modal
        title="新建补料"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => createForm.submit()}
        confirmLoading={busy}
        destroyOnClose
        width={640}
      >
        <Form
          form={createForm}
          name="siCreate"
          layout="vertical"
          preserve={false}
          onFinish={(values) => void doCreate(values)}
        >
          <Space wrap>
            <Form.Item name="vgmWeightKg" label="VGM 重量(KG)">
              <InputNumber min={0} style={{ width: 150 }} />
            </Form.Item>
            <Form.Item name="vgmMethod" label="VGM 方法">
              <Select style={{ width: 180 }} allowClear options={VGM_METHOD_OPTIONS} />
            </Form.Item>
            <Form.Item name="vgmCertNo" label="VGM 证书号">
              <Input style={{ width: 180 }} />
            </Form.Item>
          </Space>
          <Space wrap>
            <Form.Item name="amsNo" label="AMS 号">
              <Input style={{ width: 140 }} />
            </Form.Item>
            <Form.Item name="ensNo" label="ENS 号">
              <Input style={{ width: 140 }} />
            </Form.Item>
            <Form.Item name="afrNo" label="AFR 号">
              <Input style={{ width: 140 }} />
            </Form.Item>
            <Form.Item name="isrNo" label="ISR 号">
              <Input style={{ width: 140 }} />
            </Form.Item>
          </Space>
          <Form.Item name="isDangerous" label="危险品" valuePropName="checked">
            <Switch />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="驳回补料"
        open={rejectRow !== null}
        onCancel={() => setRejectRow(null)}
        onOk={() => rejectForm.submit()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form
          form={rejectForm}
          name="siReject"
          layout="vertical"
          preserve={false}
          onFinish={(values) => void doReject(values)}
        >
          <Form.Item
            name="reason"
            label="驳回原因"
            rules={[{ required: true, message: '请填写驳回原因' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
