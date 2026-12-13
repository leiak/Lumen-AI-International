/**
 * Lumen Admin — 采购订单详情（Iteration 4.21, T5）.
 *
 * 主表 + 明细（含 `receivedQty` 累计）+ 状态动作：
 *   DRAFT            → 提交（purchase:order）
 *   SUBMITTED        → 确认 / 取消（purchase:order，取消必填原因）
 *   CONFIRMED        → 收货 / 取消（收货要 purchase:receive）
 *   PARTIAL_RECEIVED → 继续收货
 *   RECEIVED         → 关单（purchase:order）
 *   其余状态只读。前端只做按钮可见性，状态迁移合法性仍由后端状态机判定。
 */

import {
  App,
  Button,
  Descriptions,
  Form,
  Input,
  InputNumber,
  Modal,
  Select,
  Space,
  Spin,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { purchaseOrderService } from '@/services/procurement/order';
import type { PurchaseOrderItemView, PurchaseOrderView } from '@/services/procurement/order';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  SUBMITTED: { text: '已提交', color: 'blue' },
  CONFIRMED: { text: '已确认', color: 'cyan' },
  PARTIAL_RECEIVED: { text: '部分到货', color: 'orange' },
  RECEIVED: { text: '已到货', color: 'green' },
  CLOSED: { text: '已关单', color: 'default' },
  CANCELLED: { text: '已取消', color: 'red' },
};

const QUALITY_OPTIONS = [
  { value: 'PENDING', label: '待检' },
  { value: 'QUALIFIED', label: '合格' },
  { value: 'UNQUALIFIED', label: '不合格' },
  { value: 'REPLACE', label: '待换货' },
];

/** 收了货（含部分）才允许再收；终态不允许。 */
function canReceive(status: string) {
  return status === 'CONFIRMED' || status === 'PARTIAL_RECEIVED';
}

/** 提交后、收货前可以取消；到货与终态不可取消。 */
function canCancel(status: string) {
  return status === 'SUBMITTED' || status === 'CONFIRMED';
}

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

/** 剩余可收数量 = 订单数量 - 已收数量。 */
function remaining(item: PurchaseOrderItemView) {
  const qty = Number(item.qty ?? 0);
  const received = Number(item.receivedQty ?? 0);
  const rest = qty - received;
  return Number.isFinite(rest) && rest > 0 ? rest : 0;
}

export default function OrderDetailPage() {
  const { id } = useParams();
  const orderId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<PurchaseOrderView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [receiveOpen, setReceiveOpen] = useState(false);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [receiveForm] = Form.useForm();
  const [cancelForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(orderId)) return;
    setLoading(true);
    try {
      setData(await purchaseOrderService.get(orderId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [orderId]);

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

  const openReceive = () => {
    const items = data?.items ?? [];
    receiveForm.setFieldsValue({
      lines: items.map((it) => ({
        sku: it.sku,
        qty: remaining(it),
        qualityStatus: 'QUALIFIED',
        remark: '',
      })),
    });
    setReceiveOpen(true);
  };

  const submitReceive = async () => {
    const values = await receiveForm.validateFields();
    const lines = (values.lines ?? [])
      .map((l: Record<string, unknown>) => ({
        sku: String(l.sku ?? ''),
        qty: Number(l.qty ?? 0),
        qualityStatus: String(l.qualityStatus ?? 'QUALIFIED'),
        remark: l.remark ? String(l.remark) : undefined,
      }))
      // 本次收 0 的行不上送 —— 后端会按行做超收/未知 SKU 校验，0 行没有意义。
      .filter((l: { qty: number }) => l.qty > 0);

    if (lines.length === 0) {
      message.warning('请至少填写一行收货数量');
      return;
    }

    await run(() => purchaseOrderService.receive(orderId, { lines }), '已登记收货');
    setReceiveOpen(false);
    receiveForm.resetFields();
  };

  const submitCancel = async () => {
    const values = await cancelForm.validateFields();
    await run(() => purchaseOrderService.cancel(orderId, values.reason), '订单已取消');
    setCancelOpen(false);
    cancelForm.resetFields();
  };

  const itemColumns: ColumnsType<PurchaseOrderItemView> = [
    { title: 'SKU', dataIndex: 'sku', width: 130 },
    { title: '品名', dataIndex: 'itemName', render: (v) => v ?? '—' },
    { title: '订单数量', dataIndex: 'qty', width: 110, render: (v) => amountText(v) },
    { title: '已收数量', dataIndex: 'receivedQty', width: 110, render: (v) => amountText(v) },
    { title: '单价', dataIndex: 'unitPrice', width: 110, render: (v) => amountText(v) },
    { title: '金额', dataIndex: 'amount', width: 120, render: (v) => amountText(v) },
    {
      title: '质检状态',
      dataIndex: 'qualityStatus',
      width: 110,
      render: (v) => QUALITY_OPTIONS.find((o) => o.value === v)?.label ?? v ?? '—',
    },
    { title: '单位', dataIndex: 'uom', width: 80, render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.poStatus ?? '';
  const statusMeta = STATUS_LABEL[status] ?? { text: status, color: 'default' };

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/procurement/orders')}>返回列表</Button>
        {status === 'DRAFT' && access.canRead('purchase:order') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => purchaseOrderService.submit(orderId), '订单已提交')}
          >
            提交
          </Button>
        )}
        {status === 'SUBMITTED' && access.canRead('purchase:order') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => purchaseOrderService.confirm(orderId), '订单已确认')}
          >
            确认
          </Button>
        )}
        {canReceive(status) && access.canRead('purchase:receive') && (
          <Button type="primary" onClick={openReceive}>
            收货
          </Button>
        )}
        {canCancel(status) && access.canRead('purchase:order') && (
          <Button danger onClick={() => setCancelOpen(true)}>
            取消
          </Button>
        )}
        {status === 'RECEIVED' && access.canRead('purchase:order') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => purchaseOrderService.close(orderId), '订单已关单')}
          >
            关单
          </Button>
        )}
      </Space>

      <Descriptions title="采购订单" bordered column={3} size="small">
        <Descriptions.Item label="订单号">{data?.poNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="来源申请">{data?.prId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="供应商 ID">{data?.supplierId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="合同 ID">{data?.contractId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="订单金额">{amountText(data?.orderAmount)}</Descriptions.Item>
        <Descriptions.Item label="预计到货">{data?.eta ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="到货时间">{data?.receivedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="取消原因">{data?.cancelReason ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<PurchaseOrderItemView>
          rowKey={(r) => String(r.id ?? r.sku)}
          size="small"
          columns={itemColumns}
          dataSource={data?.items ?? []}
          pagination={false}
          locale={{ emptyText: '暂无明细' }}
        />
      </div>

      <Modal
        title="登记收货"
        open={receiveOpen}
        onCancel={() => setReceiveOpen(false)}
        onOk={() => void submitReceive()}
        confirmLoading={busy}
        destroyOnClose
        width={720}
      >
        <Form form={receiveForm} name="procurementOrderReceive" layout="vertical" preserve={false}>
          <Form.List name="lines">
            {(fields) => (
              <div>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" style={{ display: 'flex', marginBottom: 8 }}>
                    <Form.Item
                      name={[field.name, 'sku']}
                      label="SKU"
                      style={{ marginBottom: 0 }}
                    >
                      <Input disabled style={{ width: 130 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'qty']}
                      label="本次收货量"
                      style={{ marginBottom: 0 }}
                    >
                      <InputNumber min={0} style={{ width: 120 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'qualityStatus']}
                      label="质检状态"
                      style={{ marginBottom: 0 }}
                    >
                      <Select options={QUALITY_OPTIONS} style={{ width: 120 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'remark']} label="备注" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 160 }} />
                    </Form.Item>
                  </Space>
                ))}
              </div>
            )}
          </Form.List>
        </Form>
      </Modal>

      <Modal
        title="取消采购订单"
        open={cancelOpen}
        onCancel={() => setCancelOpen(false)}
        onOk={() => void submitCancel()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={cancelForm} name="procurementOrderCancel" layout="vertical" preserve={false}>
          <Form.Item name="reason" label="取消原因" rules={[{ required: true, message: '请填写取消原因' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
