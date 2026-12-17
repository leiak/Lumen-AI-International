/**
 * Lumen Admin — 退货申请详情（Iteration 4.24, T5）.
 *
 * V53 的 RETURN_REQUEST 状态机逐格渲染（规格 §3.3）：
 *   DRAFT→提交审批 / PENDING_APPROVAL→审批通过|驳回 / APPROVED→下发指令 /
 *   EXECUTING→收货验收|拒收 / RECEIVED→质检 / INSPECTING→质检处置 /
 *   PROCESSED→退费核销|关单 / REFUNDED|REJECTED→关单 / CLOSED 终态。
 * RETURN_ORDER 的 RESTOCKED/REPAIRED/SCRAPPED 中间态由 dispose 内部驱动，页面只读展示。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { reverseService } from '@/services/reverse/reverse';
import type {
  InspectionView,
  ReturnItemView,
  ReturnOrderView,
  ReturnRequestView,
} from '@/services/reverse/reverse';
import { RETURN_TYPE_LABEL, REQUEST_STATUS_LABEL } from '@/pages/Reverse/List';

type ActionKind =
  | 'SUBMIT'
  | 'APPROVE'
  | 'REJECT'
  | 'DISPATCH'
  | 'RECEIVE'
  | 'REJECT_SHIPMENT'
  | 'INSPECT'
  | 'DISPOSE'
  | 'REFUND'
  | 'CLOSE';

const ORDER_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING_RECEIVE: { text: '待收货', color: 'default' },
  RECEIVED: { text: '已收货', color: 'processing' },
  INSPECTING: { text: '质检中', color: 'orange' },
  RESTOCKED: { text: '已退库', color: 'green' },
  REPAIRED: { text: '已翻新', color: 'green' },
  SCRAPPED: { text: '已报废', color: 'red' },
  CLOSED: { text: '已关单', color: 'default' },
};

const BUTTONS: Record<ActionKind, string> = {
  SUBMIT: '提交审批',
  APPROVE: '审批通过',
  REJECT: '驳回',
  DISPATCH: '下发退货指令',
  RECEIVE: '收货验收',
  REJECT_SHIPMENT: '拒收',
  INSPECT: '质检',
  DISPOSE: '质检处置',
  REFUND: '退费核销',
  CLOSE: '关单',
};

/** 需要弹窗的动作及其表单字段（其余直接调用）。 */
const DIALOG_KINDS = new Set<ActionKind>([
  'RECEIVE',
  'APPROVE',
  'REJECT',
  'REJECT_SHIPMENT',
  'INSPECT',
  'DISPOSE',
  'REFUND',
]);

export default function ReverseDetailPage() {
  const { id } = useParams();
  const requestId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<ReturnRequestView | null>(null);
  const [orders, setOrders] = useState<ReturnOrderView[]>([]);
  const [items, setItems] = useState<ReturnItemView[]>([]);
  const [inspections, setInspections] = useState<InspectionView[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [dialog, setDialog] = useState<ActionKind | null>(null);
  const [dialogForm] = Form.useForm();
  const [exportingOrders, setExportingOrders] = useState<'xlsx' | 'pdf' | null>(null);

  /** 导出当前申请下的逆向单（4.33）。 */
  const doExportOrders = async (format: 'xlsx' | 'pdf') => {
    setExportingOrders(format);
    try {
      const blob = await reverseService.exportOrders(format, { requestId });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `逆向单.${format}`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      message.success('已开始下载');
    } catch {
      /* 拦截器已提示 */
    } finally {
      setExportingOrders(null);
    }
  };

  const load = useCallback(async () => {
    if (!Number.isFinite(requestId)) return;
    setLoading(true);
    try {
      const request = await reverseService.getRequest(requestId);
      setData(request);
      const rows = await reverseService.listOrders({ requestId });
      setOrders(rows ?? []);
      const first = rows?.[0];
      const [itemRows, inspectionRows] = first
        ? await Promise.all([
            reverseService.items(first.id),
            reverseService.inspections(first.id),
          ])
        : [[], []];
      setItems(itemRows ?? []);
      setInspections(inspectionRows ?? []);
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

  const orderId = orders[0]?.id;

  const invoke = async (kind: ActionKind, values?: Record<string, unknown>) => {
    switch (kind) {
      case 'SUBMIT':
        return reverseService.submit(requestId);
      case 'APPROVE':
        return reverseService.approve(requestId, {
          approverId: Number(values?.approverId),
          reason: String(values?.reason ?? ''),
        });
      case 'REJECT':
        return reverseService.reject(requestId, {
          approverId: Number(values?.approverId),
          reason: String(values?.reason ?? ''),
        });
      case 'DISPATCH':
        return reverseService.dispatch(requestId);
      case 'RECEIVE':
        return reverseService.receive(orderId as number, [
          { sku: String(values?.sku ?? ''), qty: Number(values?.qty ?? 0), batchNo: String(values?.batchNo ?? '') },
        ]);
      case 'REJECT_SHIPMENT':
        return reverseService.rejectShipment(requestId, String(values?.reason ?? ''));
      case 'INSPECT':
        return reverseService.inspect(orderId as number, Number(values?.inspectedBy));
      case 'DISPOSE':
        return reverseService.dispose(orderId as number, {
          inspectedBy: values?.inspectedBy ? Number(values.inspectedBy) : undefined,
          result: String(values?.result ?? ''),
          disposition: String(values?.disposition ?? ''),
          remark: values?.remark ? String(values.remark) : undefined,
          items: [],
        });
      case 'REFUND':
        return reverseService.refund(requestId, Number(values?.amount));
      case 'CLOSE':
        return reverseService.close(requestId);
    }
  };

  const start = (kind: ActionKind) => {
    if (DIALOG_KINDS.has(kind)) {
      setDialog(kind);
      return;
    }
    void run(() => invoke(kind), BUTTONS[kind] + '成功');
  };

  const submitDialog = async () => {
    if (!dialog) return;
    const values = await dialogForm.validateFields();
    await run(() => invoke(dialog, values), BUTTONS[dialog] + '成功');
    setDialog(null);
    dialogForm.resetFields();
  };

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.requestStatus ?? '';
  const statusMeta = REQUEST_STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const canRequest = access.canRead('reverse:request');
  const canApprove = access.canRead('reverse:approve');
  const canReceive = access.canRead('reverse:receive');
  const canDispose = access.canRead('reverse:dispose');
  const canClose = canDispose;

  const actions: Array<{ kind: ActionKind; enabled: boolean }> = [
    { kind: 'SUBMIT', enabled: status === 'DRAFT' && canRequest },
    { kind: 'APPROVE', enabled: status === 'PENDING_APPROVAL' && canApprove },
    { kind: 'REJECT', enabled: status === 'PENDING_APPROVAL' && canApprove },
    { kind: 'DISPATCH', enabled: status === 'APPROVED' && canRequest },
    { kind: 'RECEIVE', enabled: status === 'EXECUTING' && canReceive && orderId !== undefined },
    { kind: 'REJECT_SHIPMENT', enabled: status === 'EXECUTING' && canReceive },
    { kind: 'INSPECT', enabled: status === 'RECEIVED' && canDispose && orderId !== undefined },
    { kind: 'DISPOSE', enabled: status === 'INSPECTING' && canDispose && orderId !== undefined },
    { kind: 'REFUND', enabled: status === 'PROCESSED' && canDispose },
    { kind: 'CLOSE', enabled: ['PROCESSED', 'REFUNDED', 'REJECTED'].includes(status) && canClose },
  ];

  const orderColumns: ColumnsType<ReturnOrderView> = [
    { title: '逆向单号', dataIndex: 'returnOrderNo', width: 180 },
    {
      title: '状态',
      dataIndex: 'returnOrderStatus',
      width: 110,
      render: (v) => {
        const m = ORDER_STATUS_LABEL[v ?? ''] ?? { text: v ?? '—', color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '退货运费', dataIndex: 'returnFreight', width: 110, align: 'right' },
    { title: '退费金额', dataIndex: 'refundAmount', width: 110, align: 'right' },
  ];

  const itemColumns: ColumnsType<ReturnItemView> = [
    { title: 'SKU', dataIndex: 'sku', width: 160 },
    { title: '数量', dataIndex: 'qty', width: 90, align: 'right' },
    { title: '批次', dataIndex: 'batchNo', width: 130 },
    { title: '处置', dataIndex: 'disposition', width: 130 },
  ];

  const inspectionColumns: ColumnsType<InspectionView> = [
    { title: '质检人 ID', dataIndex: 'inspectedBy', width: 110 },
    { title: '结果', dataIndex: 'result', width: 120 },
    { title: '处置', dataIndex: 'disposition', width: 130 },
    { title: '备注', dataIndex: 'remark' },
  ];

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/reverse/requests')}>返回列表</Button>
        {actions
          .filter((a) => a.enabled)
          .map((a) => (
            <Button
              key={a.kind}
              type={a.kind === 'APPROVE' || a.kind === 'DISPATCH' ? 'primary' : 'default'}
              danger={a.kind === 'REJECT' || a.kind === 'REJECT_SHIPMENT'}
              loading={busy}
              onClick={() => start(a.kind)}
            >
              {BUTTONS[a.kind]}
            </Button>
          ))}
      </Space>

      <Descriptions title="退货申请" bordered column={3} size="small">
        <Descriptions.Item label="退货单号">{data?.returnNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="退货类型">
          {RETURN_TYPE_LABEL[data?.returnType ?? ''] ?? (data?.returnType ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="客户 ID">{data?.customerId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="退货数量">{data?.returnQty ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="审批人 ID">{data?.approverId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="审批时间">{data?.decisionAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="原因">{data?.reason ?? '—'}</Descriptions.Item>
      </Descriptions>

      <Table<ReturnOrderView>
        style={{ marginTop: 16 }}
        rowKey="id"
        title={() => (
          <Space>
            <span>逆向单</span>
            {access.canRead('reverse:view') ? (
              <>
                <Button
                  size="small"
                  loading={exportingOrders === 'xlsx'}
                  onClick={() => void doExportOrders('xlsx')}
                >
                  导出 Excel
                </Button>
                <Button
                  size="small"
                  loading={exportingOrders === 'pdf'}
                  onClick={() => void doExportOrders('pdf')}
                >
                  导出 PDF
                </Button>
              </>
            ) : null}
          </Space>
        )}
        columns={orderColumns}
        dataSource={orders}
        pagination={false}
        size="small"
        locale={{ emptyText: '暂无逆向单' }}
      />

      <Table<ReturnItemView>
        style={{ marginTop: 16 }}
        rowKey={(r) => String(r.id ?? r.sku)}
        title={() => '收货明细'}
        columns={itemColumns}
        dataSource={items}
        pagination={false}
        size="small"
        locale={{ emptyText: '暂无明细' }}
      />

      <Table<InspectionView>
        style={{ marginTop: 16 }}
        rowKey={(r) => String(r.id ?? r.inspectedBy)}
        title={() => '质检记录'}
        columns={inspectionColumns}
        dataSource={inspections}
        pagination={false}
        size="small"
        locale={{ emptyText: '暂无质检记录' }}
      />

      <Modal
        title={dialog ? BUTTONS[dialog] : ''}
        open={dialog !== null}
        onCancel={() => setDialog(null)}
        onOk={() => void submitDialog()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={dialogForm} name="reverseActionForm" layout="vertical" preserve={false}>
          {(dialog === 'APPROVE' || dialog === 'REJECT') && (
            <>
              <Form.Item name="approverId" label="审批人 ID" rules={[{ required: true }]}>
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item name="reason" label="审批意见">
                <Input.TextArea rows={3} />
              </Form.Item>
            </>
          )}
          {dialog === 'REJECT_SHIPMENT' && (
            <Form.Item name="reason" label="拒收原因" rules={[{ required: true }]}>
              <Input.TextArea rows={3} />
            </Form.Item>
          )}
          {dialog === 'RECEIVE' && (
            <>
              <Form.Item name="sku" label="SKU" rules={[{ required: true }]}>
                <Input />
              </Form.Item>
              <Form.Item name="qty" label="收货数量" rules={[{ required: true }]}>
                <InputNumber min={0} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item name="batchNo" label="批次">
                <Input />
              </Form.Item>
            </>
          )}
          {dialog === 'INSPECT' && (
            <Form.Item name="inspectedBy" label="质检人 ID" rules={[{ required: true }]}>
              <InputNumber min={1} style={{ width: '100%' }} />
            </Form.Item>
          )}
          {dialog === 'DISPOSE' && (
            <>
              <Form.Item name="inspectedBy" label="质检人 ID">
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
              <Form.Item name="result" label="处置结果" rules={[{ required: true }]}>
                <Input />
              </Form.Item>
              <Form.Item name="disposition" label="处置方式" rules={[{ required: true }]}>
                <Input />
              </Form.Item>
              <Form.Item name="remark" label="备注">
                <Input.TextArea rows={2} />
              </Form.Item>
            </>
          )}
          {dialog === 'REFUND' && (
            <Form.Item name="amount" label="退费金额" rules={[{ required: true }]}>
              <InputNumber min={0} style={{ width: '100%' }} />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </div>
  );
}
