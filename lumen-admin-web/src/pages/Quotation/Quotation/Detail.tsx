/**
 * Lumen Admin — 报价详情（Iteration 4.22, T4）.
 *
 * 主表 + 费用明细 + 毛利护栏展示。动作按 QUOTATION 状态机给按钮：
 *   DRAFT            → 提交（quotation:submit）
 *   PENDING_APPROVAL → 通过（quotation:approve）/ 驳回（quotation:reject，原因必填）
 *   APPROVED         → 发送（quotation:send，锁价锁汇率）
 *   SENT / VIEWED    → 撤回（quotation:withdraw）
 * 其余状态只读。前端只做按钮可见性，状态迁移合法性由后端状态机判定。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { quotationService } from '@/services/quotation/quotation';
import type { QuotationItemView, QuotationView } from '@/services/quotation/quotation';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_APPROVAL: { text: '待审批', color: 'orange' },
  APPROVAL_REJECTED: { text: '已驳回', color: 'red' },
  APPROVED: { text: '已通过', color: 'blue' },
  SENT: { text: '已发送', color: 'processing' },
  VIEWED: { text: '客户已读', color: 'cyan' },
  ACCEPTED: { text: '已采纳', color: 'green' },
  REJECTED: { text: '已拒绝', color: 'red' },
  EXPIRED: { text: '已过期', color: 'default' },
  WITHDRAWN: { text: '已撤回', color: 'default' },
  VOIDED: { text: '已作废', color: 'default' },
  CLOSED: { text: '已归档', color: 'default' },
};

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

function pctText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? `${n.toFixed(2)}%` : String(value);
}

function statusTag(status?: string) {
  if (!status) return '—';
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

/** 毛利护栏的展示口径：低于 15% 标红提示（阈值本身由后端 EP-1 判定，前端只提示）。 */
function marginColor(pct?: number) {
  const n = Number(pct);
  if (!Number.isFinite(n)) return undefined;
  return n < 15 ? '#cf1322' : '#3f8600';
}

export default function QuotationDetailPage() {
  const { id } = useParams();
  const quotationId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<QuotationView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectForm] = Form.useForm();
  // 4.62 费用行手工编辑
  const [itemsOpen, setItemsOpen] = useState(false);
  const [itemsSaving, setItemsSaving] = useState(false);
  const [itemsForm] = Form.useForm();

  const openItemsModal = () => {
    itemsForm.resetFields();
    itemsForm.setFieldsValue({
      discountAmount: data?.discountAmount ?? 0,
      items: (data?.items ?? []).map((it) => ({
        feeType: it.feeType,
        feeName: it.feeName,
        feeCategory: it.feeCategory,
        calcBasis: it.calcBasis,
        qty: it.qty,
        unitPrice: it.unitPrice,
        costAmount: it.costAmount,
        currencyCode: it.currencyCode,
      })),
    });
    setItemsOpen(true);
  };

  const submitItems = async () => {
    const values = await itemsForm.validateFields();
    const items = ((values.items ?? []) as Array<Record<string, unknown>>).map((it) => ({
      feeType: String(it.feeType ?? ''),
      feeName: String(it.feeName ?? ''),
      ...(it.feeCategory ? { feeCategory: String(it.feeCategory) } : {}),
      calcBasis: String(it.calcBasis ?? ''),
      qty: Number(it.qty),
      unitPrice: Number(it.unitPrice),
      ...(it.costAmount === undefined || it.costAmount === null
        ? {}
        : { costAmount: Number(it.costAmount) }),
      ...(it.currencyCode ? { currencyCode: String(it.currencyCode) } : {}),
    }));
    const discountAmount =
      values.discountAmount === undefined || values.discountAmount === null
        ? undefined
        : Number(values.discountAmount);
    setItemsSaving(true);
    try {
      await quotationService.updateItems(quotationId, { discountAmount, items });
      message.success('费用行已保存');
      setItemsOpen(false);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setItemsSaving(false);
    }
  };

  const load = useCallback(async () => {
    if (!Number.isFinite(quotationId)) return;
    setLoading(true);
    try {
      setData(await quotationService.get(quotationId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [quotationId]);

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
    await run(() => quotationService.reject(quotationId, String(values.reason)), '报价已驳回');
    setRejectOpen(false);
    rejectForm.resetFields();
  };

  const itemColumns: ColumnsType<QuotationItemView> = [
    { title: '费用类型', dataIndex: 'feeType', width: 150, render: (v) => v ?? '—' },
    { title: '费用名称', dataIndex: 'feeName', render: (v) => v ?? '—' },
    { title: '类别', dataIndex: 'feeCategory', width: 110, render: (v) => v ?? '—' },
    { title: '计费基准', dataIndex: 'calcBasis', width: 130, render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 90, render: (v) => v ?? '—' },
    { title: '单价', dataIndex: 'unitPrice', width: 110, render: (v) => amountText(v) },
    { title: '金额', dataIndex: 'amount', width: 120, render: (v) => amountText(v) },
    { title: '成本', dataIndex: 'costAmount', width: 120, render: (v) => amountText(v) },
    { title: '币种', dataIndex: 'currencyCode', width: 80, render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.quotationStatus ?? '';

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/quotation/quotations')}>返回列表</Button>
        {(status === 'DRAFT' || status === 'APPROVAL_REJECTED') && access.canRead('quotation:create') && (
          <Button onClick={openItemsModal}>编辑费用行</Button>
        )}
        {(status === 'DRAFT' || status === 'APPROVAL_REJECTED') && access.canRead('quotation:submit') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => quotationService.submit(quotationId), '已提交审批')}
          >
            提交
          </Button>
        )}
        {status === 'PENDING_APPROVAL' && access.canRead('quotation:approve') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => quotationService.approve(quotationId), '审批已通过')}
          >
            通过
          </Button>
        )}
        {status === 'PENDING_APPROVAL' && access.canRead('quotation:reject') && (
          <Button danger onClick={() => setRejectOpen(true)}>
            驳回
          </Button>
        )}
        {status === 'APPROVED' && access.canRead('quotation:send') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => quotationService.send(quotationId), '已锁价并发送')}
          >
            发送
          </Button>
        )}
        {(status === 'SENT' || status === 'VIEWED') && access.canRead('quotation:withdraw') && (
          <Button
            danger
            loading={busy}
            onClick={() => void run(() => quotationService.withdraw(quotationId), '报价已撤回')}
          >
            撤回
          </Button>
        )}
      </Space>

      <Descriptions title="报价单" bordered column={3} size="small">
        <Descriptions.Item label="报价单号">{data?.quotationNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="业务状态">{statusTag(data?.quotationStatus)}</Descriptions.Item>
        <Descriptions.Item label="审批状态">{statusTag(data?.approvalStatus)}</Descriptions.Item>
        <Descriptions.Item label="询价 ID">{data?.inquiryId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="客户 ID">{data?.customerId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="币种">{data?.currencyCode ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="小计">{amountText(data?.subtotalAmount)}</Descriptions.Item>
        <Descriptions.Item label="折扣">{amountText(data?.discountAmount)}</Descriptions.Item>
        <Descriptions.Item label="总额">{amountText(data?.totalAmount)}</Descriptions.Item>
        <Descriptions.Item label="成本合计">{amountText(data?.costTotal)}</Descriptions.Item>
        <Descriptions.Item label="毛利">{amountText(data?.grossProfit)}</Descriptions.Item>
        <Descriptions.Item label="毛利率">
          <span style={{ color: marginColor(data?.grossMarginPct) }}>
            {pctText(data?.grossMarginPct)}
          </span>
        </Descriptions.Item>
        <Descriptions.Item label="有效期至">{data?.validUntil ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="锁定汇率">{data?.lockedFxRate ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="锁价时间">{data?.priceLockedAt ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<QuotationItemView>
          rowKey={(r) => String(r.id ?? r.feeType)}
          size="small"
          columns={itemColumns}
          dataSource={data?.items ?? []}
          pagination={false}
          locale={{ emptyText: '暂无费用明细' }}
        />
      </div>

      <Modal
        title="驳回报价"
        open={rejectOpen}
        onCancel={() => setRejectOpen(false)}
        onOk={() => void submitReject()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={rejectForm} name="quotationReject" layout="vertical" preserve={false}>
          <Form.Item name="reason" label="驳回原因" rules={[{ required: true, message: '请填写驳回原因' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="费用行编辑"
        width={980}
        open={itemsOpen}
        onCancel={() => setItemsOpen(false)}
        onOk={() => void submitItems()}
        confirmLoading={itemsSaving}
        okText="保存费用行"
        destroyOnClose
      >
        <Form form={itemsForm} name="quotationItemsEdit" layout="vertical" preserve={false}>
          <Form.Item name="discountAmount" label="折扣金额">
            <InputNumber min={0} style={{ width: 200 }} />
          </Form.Item>
          <Form.List name="items">
            {(fields, { add, remove }) => (
              <div>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" wrap>
                    <Form.Item
                      name={[field.name, 'feeType']}
                      label="费用类型"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <Input style={{ width: 140 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'feeName']}
                      label="费用名称"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <Input style={{ width: 120 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'feeCategory']} label="类别">
                      <Input style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'calcBasis']}
                      label="计费基准"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <Input style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'qty']}
                      label="数量"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={0} style={{ width: 90 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'unitPrice']}
                      label="单价"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'costAmount']} label="成本">
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'currencyCode']} label="币种">
                      <Input style={{ width: 80 }} />
                    </Form.Item>
                    <Button type="link" danger onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </Space>
                ))}
                <Button
                  type="dashed"
                  onClick={() => add({ calcBasis: 'TICKET', currencyCode: data?.currencyCode })}
                >
                  新增费用行
                </Button>
              </div>
            )}
          </Form.List>
        </Form>
      </Modal>
    </div>
  );
}
