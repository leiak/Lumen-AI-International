/**
 * Lumen Admin — Procurement RFQ & multi-round quotation workbench (Iteration 4.52).
 *
 * ProTable over `GET /api/v1/procurement/rfqs`. Actions follow the `RFQ` state machine (V63):
 *   DRAFT     → 发布 / 取消
 *   OPEN      → 提交报价 / 截止本轮 / 取消
 *   CLOSED    → 下一轮 / 授标 / 取消
 *   AWARDED   → 转采购订单（已转展示 PO #id）
 *   CANCELLED → only 详情
 *
 * 详情弹窗列出各轮报价；授标弹窗基于 compare 按金额排名选择中标报价。
 * All writes are guarded by `purchase:rfq:manage`; reads by `purchase:rfq:view`.
 */

import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App as AntApp, Button, Form, Input, InputNumber, Modal, Space, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import {
  rfqService,
  type CompareRow,
  type Rfq,
  type RfqQuote,
} from '@/services/procurement/rfq';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  OPEN: { text: '报价中', color: 'blue' },
  CLOSED: { text: '已截止', color: 'gold' },
  AWARDED: { text: '已授标', color: 'green' },
  CANCELLED: { text: '已取消', color: 'red' },
};

const QUOTE_STATUS_LABEL: Record<string, string> = {
  SUBMITTED: '有效',
  WITHDRAWN: '已撤回',
  AWARDED: '中标',
  NOT_AWARDED: '未中标',
};

function amountText(value: number | string | null | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

/** Page wrapper at `pages/Procurement/Rfq/List.tsx` re-exports this. */
export default function RfqList() {
  const actionRef = useRef<ActionType>();
  const { message: antMessage } = AntApp.useApp();
  const access = useAccess();
  const canManage = access.canRead('purchase:rfq:manage');

  // 弹窗表单字段统一 rfq 前缀，避免与 ProTable 查询表单同名 DOM id 冲突。
  const [createForm] = Form.useForm();
  const [quoteForm] = Form.useForm();
  const [createOpen, setCreateOpen] = useState(false);
  const [quoteTarget, setQuoteTarget] = useState<Rfq | null>(null);
  const [awardTarget, setAwardTarget] = useState<Rfq | null>(null);
  const [compareRows, setCompareRows] = useState<CompareRow[]>([]);
  const [cancelTarget, setCancelTarget] = useState<Rfq | null>(null);
  const [cancelReason, setCancelReason] = useState('');
  const [detailTarget, setDetailTarget] = useState<Rfq | null>(null);
  const [detailQuotes, setDetailQuotes] = useState<RfqQuote[]>([]);

  const run = async (id: number, action: 'open' | 'closeRound' | 'nextRound' | 'convertToPo', label: string) => {
    try {
      await rfqService[action](id);
      antMessage.success(`${label}成功`);
      actionRef.current?.reload();
    } catch {
      antMessage.error(`${label}失败`);
    }
  };

  const confirmCreate = async () => {
    try {
      const v = await createForm.validateFields();
      const items = ((v.rfqItems ?? []) as Array<{ sku?: string; qty?: number }>)
        .filter((i) => i && i.sku && i.qty != null)
        .map((i) => ({ sku: String(i.sku).trim(), qty: Number(i.qty), uom: 'EA' }));
      if (items.length === 0) {
        antMessage.error('请至少添加一条询价明细');
        return;
      }
      const supplierIds = String(v.rfqSuppliers ?? '')
        .split(/[,，\s]+/)
        .map((s) => s.trim())
        .filter(Boolean)
        .map(Number)
        .filter((n) => Number.isFinite(n) && n > 0);
      await rfqService.create({
        title: String(v.rfqTitle).trim(),
        prId: v.rfqPrId ? Number(v.rfqPrId) : undefined,
        currencyCode: v.rfqCurrency?.trim() || 'CNY',
        remark: v.rfqRemark?.trim() || undefined,
        items,
        supplierIds,
      });
      antMessage.success('新建询价单成功');
      setCreateOpen(false);
      createForm.resetFields();
      actionRef.current?.reload();
    } catch {
      antMessage.error('新建询价单失败');
    }
  };

  const openQuote = (row: Rfq) => {
    quoteForm.resetFields();
    quoteForm.setFieldsValue({
      rfqSupplierId: row.supplierIds?.[0],
      rfqLeadDays: 7,
    });
    setQuoteTarget(row);
  };

  const confirmQuote = async () => {
    if (!quoteTarget) return;
    try {
      const v = await quoteForm.validateFields();
      const prices = (v.rfqPrices ?? {}) as Record<string, number>;
      await rfqService.submitQuote(quoteTarget.id, {
        supplierId: Number(v.rfqSupplierId),
        leadDays: v.rfqLeadDays != null ? Number(v.rfqLeadDays) : undefined,
        items: quoteTarget.items.map((it) => ({
          sku: it.sku,
          unitPrice: Number(prices[it.sku]),
        })),
      });
      antMessage.success('提交报价成功');
      setQuoteTarget(null);
      actionRef.current?.reload();
    } catch {
      antMessage.error('提交报价失败');
    }
  };

  const openAward = async (row: Rfq) => {
    setAwardTarget(row);
    setCompareRows([]);
    try {
      const res = await rfqService.compare(row.id);
      setCompareRows(res.rows ?? []);
    } catch {
      antMessage.error('加载报价对比失败');
    }
  };

  const confirmAward = async (quoteId: number) => {
    if (!awardTarget) return;
    try {
      await rfqService.award(awardTarget.id, quoteId);
      antMessage.success('授标成功');
      setAwardTarget(null);
      actionRef.current?.reload();
    } catch {
      antMessage.error('授标失败');
    }
  };

  const confirmCancel = async () => {
    if (!cancelTarget) return;
    try {
      await rfqService.cancel(cancelTarget.id, cancelReason.trim() || undefined);
      antMessage.success('取消询价成功');
      setCancelTarget(null);
      setCancelReason('');
      actionRef.current?.reload();
    } catch {
      antMessage.error('取消询价失败');
    }
  };

  const openDetail = async (row: Rfq) => {
    setDetailTarget(row);
    setDetailQuotes([]);
    try {
      const quotes = await rfqService.quotes(row.id);
      setDetailQuotes(quotes);
    } catch {
      antMessage.error('加载报价明细失败');
    }
  };

  const withdrawQuote = async (quoteId: number) => {
    if (!detailTarget) return;
    try {
      await rfqService.withdrawQuote(detailTarget.id, quoteId);
      antMessage.success('撤回报价成功');
      const quotes = await rfqService.quotes(detailTarget.id);
      setDetailQuotes(quotes);
      actionRef.current?.reload();
    } catch {
      antMessage.error('撤回报价失败');
    }
  };

  const columns: ProColumns<Rfq>[] = [
    { title: '询价单号', dataIndex: 'rfqNo', width: 170, hideInSearch: true },
    { title: '标题', dataIndex: 'title', hideInSearch: true },
    { title: '关联申请', dataIndex: 'prId', width: 100, hideInSearch: true, render: (_, r) => r.prId ?? '—' },
    { title: '轮次', dataIndex: 'currentRound', width: 80, hideInSearch: true, render: (_, r) => `第 ${r.currentRound} 轮` },
    { title: '币种', dataIndex: 'currencyCode', width: 80, hideInSearch: true },
    {
      title: '截止时间',
      dataIndex: 'deadline',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.deadline ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => {
        const m = STATUS_LABEL[r.rfqStatus] ?? { text: r.rfqStatus, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '受邀供应商',
      dataIndex: 'supplierIds',
      width: 140,
      hideInSearch: true,
      render: (_, r) => (r.supplierIds?.length ? r.supplierIds.join(', ') : '—'),
    },
    {
      title: '中标供应商',
      dataIndex: 'awardedSupplierId',
      width: 110,
      hideInSearch: true,
      render: (_, r) => r.awardedSupplierId ?? '—',
    },
    {
      title: '中标金额',
      dataIndex: 'awardedAmount',
      width: 120,
      hideInSearch: true,
      render: (_, r) => amountText(r.awardedAmount),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 300,
      render: (_, r) => {
        const actions: React.ReactNode[] = [
          <Button key="detail" type="link" size="small" onClick={() => openDetail(r)}>
            详情
          </Button>,
        ];
        if (canManage) {
          if (r.rfqStatus === 'DRAFT') {
            actions.push(
              <Button key="open" type="link" size="small" onClick={() => run(r.id, 'open', '发布询价')}>
                发布
              </Button>,
              <Button key="cancel" type="link" size="small" danger onClick={() => setCancelTarget(r)}>
                取消
              </Button>,
            );
          }
          if (r.rfqStatus === 'OPEN') {
            actions.push(
              <Button key="quote" type="link" size="small" onClick={() => openQuote(r)}>
                提交报价
              </Button>,
              <Button key="close" type="link" size="small" onClick={() => run(r.id, 'closeRound', '截止本轮')}>
                截止本轮
              </Button>,
              <Button key="cancel" type="link" size="small" danger onClick={() => setCancelTarget(r)}>
                取消
              </Button>,
            );
          }
          if (r.rfqStatus === 'CLOSED') {
            actions.push(
              <Button key="next" type="link" size="small" onClick={() => run(r.id, 'nextRound', '开启下一轮')}>
                下一轮
              </Button>,
              <Button key="award" type="link" size="small" onClick={() => openAward(r)}>
                授标
              </Button>,
              <Button key="cancel" type="link" size="small" danger onClick={() => setCancelTarget(r)}>
                取消
              </Button>,
            );
          }
          if (r.rfqStatus === 'AWARDED') {
            if (r.poId) {
              actions.push(
                <Tag key="po" color="green" style={{ marginInlineEnd: 0 }}>
                  PO #{r.poId}
                </Tag>,
              );
            } else {
              actions.push(
                <Button key="po" type="link" size="small" onClick={() => run(r.id, 'convertToPo', '转采购订单')}>
                  转采购订单
                </Button>,
              );
            }
          }
        }
        return actions.length ? <Space size={0}>{actions}</Space> : null;
      },
    },
  ];

  return (
    <>
      <ProTable<Rfq>
        headerTitle="采购询比价"
        actionRef={actionRef}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        toolBarRender={() =>
          canManage
            ? [
                <Button
                  key="create"
                  type="primary"
                  onClick={() => {
                    createForm.resetFields();
                    createForm.setFieldsValue({ rfqCurrency: 'CNY' });
                    setCreateOpen(true);
                  }}
                >
                  新建询价
                </Button>,
              ]
            : []
        }
        request={async (params) => {
          const data = await rfqService.list({ status: (params.status as string) || undefined });
          return { data, total: data.length, success: true };
        }}
        pagination={{ pageSize: 20 }}
      />

      <Modal
        title="新建询价单"
        open={createOpen}
        onOk={confirmCreate}
        onCancel={() => setCreateOpen(false)}
        okText="确认"
        cancelText="返回"
      >
        <Form form={createForm} layout="vertical">
          <Form.Item label="询价标题" name="rfqTitle" rules={[{ required: true, message: '请输入询价标题' }]}>
            <Input placeholder="如：包装材料年度询价" maxLength={255} />
          </Form.Item>
          <Form.Item label="关联采购申请 ID" name="rfqPrId">
            <InputNumber min={1} precision={0} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="币种" name="rfqCurrency">
            <Input placeholder="CNY" />
          </Form.Item>
          <Form.List name="rfqItems">
            {(fields, { add, remove }) => (
              <>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" style={{ display: 'flex', marginBottom: 8 }}>
                    <Form.Item name={[field.name, 'sku']} rules={[{ required: true, message: '请输入 SKU' }]}>
                      <Input placeholder="SKU" style={{ width: 140 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'qty']} rules={[{ required: true, message: '请输入数量' }]}>
                      <InputNumber min={0.0001} placeholder="数量" style={{ width: 110 }} />
                    </Form.Item>
                    <Button type="link" danger onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </Space>
                ))}
                <Button type="dashed" onClick={() => add({ uom: 'EA' })} block>
                  添加明细
                </Button>
              </>
            )}
          </Form.List>
          <Form.Item
            label="受邀供应商 ID（逗号分隔）"
            name="rfqSuppliers"
            rules={[{ required: true, message: '请输入受邀供应商 ID' }]}
          >
            <Input placeholder="如：9,10" />
          </Form.Item>
          <Form.Item label="备注" name="rfqRemark">
            <Input.TextArea rows={2} maxLength={500} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title={quoteTarget ? `提交报价 · ${quoteTarget.rfqNo}（第 ${quoteTarget.currentRound} 轮）` : '提交报价'}
        open={quoteTarget != null}
        onOk={confirmQuote}
        onCancel={() => setQuoteTarget(null)}
        okText="确认"
        cancelText="返回"
      >
        <Form form={quoteForm} layout="vertical">
          <Form.Item label="供应商 ID" name="rfqSupplierId" rules={[{ required: true, message: '请输入供应商 ID' }]}>
            <InputNumber min={1} precision={0} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item label="交期天数" name="rfqLeadDays">
            <InputNumber min={0} precision={0} style={{ width: '100%' }} />
          </Form.Item>
          {(quoteTarget?.items ?? []).map((item) => (
            <Form.Item
              key={item.sku}
              label={`单价 · ${item.sku}（数量 ${item.qty}）`}
              name={['rfqPrices', item.sku]}
              rules={[{ required: true, message: '请输入单价' }]}
            >
              <InputNumber min={0} precision={4} style={{ width: '100%' }} />
            </Form.Item>
          ))}
        </Form>
      </Modal>

      <Modal
        title={awardTarget ? `授标 · ${awardTarget.rfqNo}（第 ${awardTarget.currentRound} 轮）` : '授标'}
        open={awardTarget != null}
        onCancel={() => setAwardTarget(null)}
        footer={null}
      >
        {compareRows.length === 0 ? (
          <p>本轮暂无可比较的报价</p>
        ) : (
          compareRows.map((row) => (
            <div
              key={row.quoteId}
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                padding: '6px 0',
                borderBottom: '1px solid #f0f0f0',
              }}
            >
              <span>
                {row.rank != null ? `#${row.rank}` : '—'} · 供应商 {row.supplierId} · 金额{' '}
                {amountText(row.totalAmount)} · {QUOTE_STATUS_LABEL[row.quoteStatus] ?? row.quoteStatus}
              </span>
              {canManage && row.quoteStatus === 'SUBMITTED' ? (
                <Button type="link" size="small" onClick={() => confirmAward(row.quoteId)}>
                  选定
                </Button>
              ) : null}
            </div>
          ))
        )}
      </Modal>

      <Modal
        title={cancelTarget ? `取消询价 · ${cancelTarget.rfqNo}` : '取消询价'}
        open={cancelTarget != null}
        onOk={confirmCancel}
        onCancel={() => setCancelTarget(null)}
        okText="确认"
        cancelText="返回"
        okButtonProps={{ danger: true }}
      >
        <Input
          placeholder="请输入取消原因"
          aria-label="取消原因"
          value={cancelReason}
          onChange={(e) => setCancelReason(e.target.value)}
          maxLength={255}
        />
      </Modal>

      <Modal
        title={detailTarget ? `询价详情 · ${detailTarget.rfqNo}` : '询价详情'}
        open={detailTarget != null}
        onCancel={() => setDetailTarget(null)}
        footer={null}
        width={720}
      >
        {detailTarget ? (
          <>
            <p>
              标题：{detailTarget.title} · 状态：
              {(STATUS_LABEL[detailTarget.rfqStatus] ?? { text: detailTarget.rfqStatus }).text}
              {' '}· 当前第 {detailTarget.currentRound} 轮
            </p>
            <p>
              需求明细：
              {(detailTarget.items ?? []).map((it) => `${it.sku}×${it.qty}`).join('，') || '—'}
            </p>
            <p>受邀供应商：{(detailTarget.supplierIds ?? []).join(', ') || '—'}</p>
            {detailQuotes.length === 0 ? (
              <p>暂无报价</p>
            ) : (
              detailQuotes.map((q) => (
                <div
                  key={q.id}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    padding: '4px 0',
                    borderBottom: '1px solid #f0f0f0',
                  }}
                >
                  <span>
                    第 {q.roundNo} 轮 · 供应商 {q.supplierId} · 合计 {amountText(q.totalAmount)} ·{' '}
                    {QUOTE_STATUS_LABEL[q.quoteStatus] ?? q.quoteStatus} · 修订 {q.revision}
                  </span>
                  {canManage && detailTarget.rfqStatus === 'OPEN' && q.quoteStatus === 'SUBMITTED' ? (
                    <Button type="link" size="small" danger onClick={() => withdrawQuote(q.id)}>
                      撤回
                    </Button>
                  ) : null}
                </div>
              ))
            )}
          </>
        ) : null}
      </Modal>
    </>
  );
}
