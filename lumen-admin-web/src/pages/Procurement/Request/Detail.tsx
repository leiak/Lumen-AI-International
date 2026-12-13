/**
 * Lumen Admin — 采购申请详情（Iteration 4.21, T4）.
 *
 * 主表 + 明细 + 状态动作：
 *   DRAFT            → 提交审批（purchase:request）
 *   PENDING_APPROVAL → 审批通过 / 驳回（purchase:approve，驳回必填原因）
 *   APPROVED         → 转采购订单（purchase:order，弹窗选供应商/合同/ETA）
 *   其余状态只读。状态门禁只决定按钮是否出现，最终判定仍在后端状态机。
 */

import { App, Button, DatePicker, Descriptions, Form, Input, InputNumber, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import dayjs from 'dayjs';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { purchaseRequestService } from '@/services/procurement/request';
import type { PurchaseRequestItemView, PurchaseRequestView } from '@/services/procurement/request';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_APPROVAL: { text: '待审批', color: 'orange' },
  APPROVED: { text: '已批准', color: 'green' },
  REJECTED: { text: '已驳回', color: 'red' },
  CONVERTED: { text: '已转单', color: 'blue' },
};

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

export default function RequestDetailPage() {
  const { id } = useParams();
  const requestId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<PurchaseRequestView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [convertOpen, setConvertOpen] = useState(false);
  const [rejectForm] = Form.useForm();
  const [convertForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(requestId)) return;
    setLoading(true);
    try {
      setData(await purchaseRequestService.get(requestId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [requestId]);

  useEffect(() => {
    void load();
  }, [load]);

  const run = async (fn: () => Promise<unknown>, okText: string) => {
    setBusy(true);
    try {
      await fn();
      message.success(okText);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const submitReject = async () => {
    const values = await rejectForm.validateFields();
    await run(
      () => purchaseRequestService.reject(requestId, { reason: values.reason }),
      '已驳回',
    );
    setRejectOpen(false);
    rejectForm.resetFields();
  };

  const submitConvert = async () => {
    const values = await convertForm.validateFields();
    await run(
      () =>
        purchaseRequestService.convert(requestId, {
          supplierId: Number(values.supplierId),
          contractId: values.contractId === undefined ? undefined : Number(values.contractId),
          eta: values.eta ? dayjs(values.eta).format('YYYY-MM-DD') : undefined,
          remark: values.remark,
        }),
      '已转采购订单',
    );
    setConvertOpen(false);
    convertForm.resetFields();
  };

  const itemColumns: ColumnsType<PurchaseRequestItemView> = [
    { title: 'SKU', dataIndex: 'sku', width: 140 },
    { title: '品名', dataIndex: 'itemName', render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 100, render: (v) => amountText(v) },
    { title: '单价', dataIndex: 'unitPrice', width: 110, render: (v) => amountText(v) },
    { title: '金额', dataIndex: 'amount', width: 120, render: (v) => amountText(v) },
    { title: '单位', dataIndex: 'uom', width: 80, render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.requestStatus ?? '';
  const statusMeta = STATUS_LABEL[status] ?? { text: status, color: 'default' };

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/procurement/requests')}>返回列表</Button>
        {status === 'DRAFT' && access.canRead('purchase:request') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => purchaseRequestService.submit(requestId), '已提交审批')}
          >
            提交审批
          </Button>
        )}
        {status === 'PENDING_APPROVAL' && access.canRead('purchase:approve') && (
          <>
            <Button
              type="primary"
              loading={busy}
              onClick={() => void run(() => purchaseRequestService.approve(requestId, {}), '已批准')}
            >
              审批通过
            </Button>
            <Button danger onClick={() => setRejectOpen(true)}>
              驳回
            </Button>
          </>
        )}
        {status === 'APPROVED' && access.canRead('purchase:order') && (
          <Button type="primary" onClick={() => setConvertOpen(true)}>
            转采购订单
          </Button>
        )}
      </Space>

      <Descriptions title="采购申请" bordered column={3} size="small">
        <Descriptions.Item label="申请单号">{data?.prNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="来源单号">{data?.requestId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="采购类型">{data?.reqType ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="申请金额">{amountText(data?.totalAmount)}</Descriptions.Item>
        <Descriptions.Item label="预算金额">{amountText(data?.budgetAmount)}</Descriptions.Item>
        <Descriptions.Item label="币种">{data?.currencyCode ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="关联订单">{data?.poId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="审批意见">{data?.decisionReason ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<PurchaseRequestItemView>
          rowKey={(r) => String(r.id ?? r.sku)}
          size="small"
          columns={itemColumns}
          dataSource={data?.items ?? []}
          pagination={false}
          locale={{ emptyText: '暂无明细' }}
        />
      </div>

      <Modal
        title="驳回采购申请"
        open={rejectOpen}
        onCancel={() => setRejectOpen(false)}
        onOk={() => void submitReject()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={rejectForm} name="procurementRequestReject" layout="vertical" preserve={false}>
          <Form.Item name="reason" label="驳回原因" rules={[{ required: true, message: '请填写驳回原因' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="转采购订单"
        open={convertOpen}
        onCancel={() => setConvertOpen(false)}
        onOk={() => void submitConvert()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={convertForm} name="procurementRequestConvert" layout="vertical" preserve={false}>
          <Form.Item name="supplierId" label="供应商 ID" rules={[{ required: true, message: '请填写供应商 ID' }]}>
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="contractId" label="合同 ID">
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="eta" label="预计到货日">
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
