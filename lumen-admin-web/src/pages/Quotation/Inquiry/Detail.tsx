/**
 * Lumen Admin — 询价详情（Iteration 4.22, T3）.
 *
 * 动作按 V46 的 INQUIRY 状态机给按钮，状态迁移合法性仍由后端判定：
 *   PENDING_ASSIGN → 指派（inquiry:assign，填销售 ID）/ 撤回（inquiry:withdraw）
 *   ASSIGNED       → 接单（inquiry:accept）/ 转派（inquiry:forward，主管）
 *   QUOTING/QUOTED → 去创建报价（quotation:create）
 * 其余状态只读。
 */

import { App, Button, Descriptions, Drawer, Form, Input, InputNumber, Modal, Select, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { inquiryService } from '@/services/quotation/inquiry';
import type { InquiryCargoView, InquiryView } from '@/services/quotation/inquiry';
import { quotationService } from '@/services/quotation/quotation';
import type { QuotationComputeLine, QuotationComputeResult } from '@/services/quotation/quotation';

const TRIAL_CURRENCY_OPTIONS = [
  { value: 'CNY', label: 'CNY 人民币' },
  { value: 'USD', label: 'USD 美元' },
  { value: 'EUR', label: 'EUR 欧元' },
];

function fmtAmount(value?: number | string | null) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

/** 后端毛利率为比率（0.2 = 20%），展示统一乘 100. */
function fmtRatioPct(value?: number | string | null) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? `${(n * 100).toFixed(2)}%` : String(value);
}

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING_ASSIGN: { text: '待分配', color: 'orange' },
  ASSIGNED: { text: '已分配', color: 'blue' },
  QUOTING: { text: '报价中', color: 'processing' },
  QUOTED: { text: '已报价', color: 'cyan' },
  ACCEPTED: { text: '已采纳', color: 'green' },
  REJECTED: { text: '已拒绝', color: 'red' },
  EXPIRED: { text: '已过期', color: 'default' },
  WITHDRAWN: { text: '已撤回', color: 'default' },
  CLOSED: { text: '已归档', color: 'default' },
};

export default function InquiryDetailPage() {
  const { id } = useParams();
  const inquiryId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<InquiryView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [assignOpen, setAssignOpen] = useState(false);
  const [assignForm] = Form.useForm();
  // 4.62 试算抽屉
  const [trialOpen, setTrialOpen] = useState(false);
  const [trialLoading, setTrialLoading] = useState(false);
  const [trialResult, setTrialResult] = useState<QuotationComputeResult | null>(null);
  const [trialForm] = Form.useForm();

  const openTrial = () => {
    trialForm.resetFields();
    trialForm.setFieldsValue({ currencyCode: 'CNY', discountAmount: 0, feeRules: [] });
    setTrialResult(null);
    setTrialOpen(true);
  };

  const runTrial = async () => {
    const values = await trialForm.validateFields();
    const feeRules = ((values.feeRules ?? []) as Array<Record<string, unknown>>)
      .filter((r) => r && r.feeType && r.feeName)
      .map((r) => ({
        feeType: String(r.feeType),
        feeName: String(r.feeName),
        ...(r.feeCategory ? { feeCategory: String(r.feeCategory) } : {}),
        ...(r.calcBasis ? { calcBasis: String(r.calcBasis) } : {}),
        ...(r.unitPrice === undefined || r.unitPrice === null ? {} : { unitPrice: Number(r.unitPrice) }),
        ...(r.costUnitPrice === undefined || r.costUnitPrice === null
          ? {}
          : { costUnitPrice: Number(r.costUnitPrice) }),
        ...(r.currencyCode ? { currencyCode: String(r.currencyCode) } : {}),
      }));
    setTrialLoading(true);
    try {
      setTrialResult(
        await quotationService.compute({
          inquiryId,
          currencyCode: values.currencyCode as string | undefined,
          discountAmount:
            values.discountAmount === undefined || values.discountAmount === null
              ? undefined
              : Number(values.discountAmount),
          ...(feeRules.length ? { feeRules } : {}),
        }),
      );
    } catch {
      /* 拦截器已提示 */
    } finally {
      setTrialLoading(false);
    }
  };

  const load = useCallback(async () => {
    if (!Number.isFinite(inquiryId)) return;
    setLoading(true);
    try {
      setData(await inquiryService.get(inquiryId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [inquiryId]);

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

  const submitAssign = async () => {
    const values = await assignForm.validateFields();
    await run(() => inquiryService.assign(inquiryId, Number(values.salesId)), '已指派销售');
    setAssignOpen(false);
    assignForm.resetFields();
  };

  const trialColumns: ColumnsType<QuotationComputeLine> = [
    { title: '费用类型', dataIndex: 'feeType', width: 140, render: (v) => v ?? '—' },
    { title: '费用名称', dataIndex: 'feeName', render: (v) => v ?? '—' },
    { title: '计费基准', dataIndex: 'calcBasis', width: 100, render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 80, render: (v) => v ?? '—' },
    { title: '单价', dataIndex: 'unitPrice', width: 100, render: (v) => fmtAmount(v) },
    { title: '金额', dataIndex: 'amount', width: 110, render: (v) => fmtAmount(v) },
    { title: '成本', dataIndex: 'costAmount', width: 110, render: (v) => fmtAmount(v) },
    { title: '币种', dataIndex: 'currencyCode', width: 70, render: (v) => v ?? '—' },
  ];

  const cargoColumns: ColumnsType<InquiryCargoView> = [
    { title: '品名(中)', dataIndex: 'cargoNameCn', render: (v) => v ?? '—' },
    { title: '品名(英)', dataIndex: 'cargoNameEn', render: (v) => v ?? '—' },
    { title: 'HS 编码', dataIndex: 'hsCode', width: 120, render: (v) => v ?? '—' },
    { title: '包装', dataIndex: 'pkgType', width: 90, render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 90, render: (v) => v ?? '—' },
    { title: '单位', dataIndex: 'unit', width: 80, render: (v) => v ?? '—' },
    { title: '重量(KG)', dataIndex: 'weightKg', width: 110, render: (v) => v ?? '—' },
    { title: '体积(CBM)', dataIndex: 'volumeCbm', width: 110, render: (v) => v ?? '—' },
    { title: '备注', dataIndex: 'remark', render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.inquiryStatus ?? '';
  const statusMeta = STATUS_LABEL[status] ?? { text: status, color: 'default' };

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/quotation/inquiries')}>返回列表</Button>
        {status === 'PENDING_ASSIGN' && access.canRead('inquiry:assign') && (
          <Button type="primary" onClick={() => setAssignOpen(true)}>
            指派
          </Button>
        )}
        {status === 'PENDING_ASSIGN' && access.canRead('inquiry:withdraw') && (
          <Button danger loading={busy} onClick={() => void run(() => inquiryService.withdraw(inquiryId), '询价已撤回')}>
            撤回
          </Button>
        )}
        {status === 'ASSIGNED' && access.canRead('inquiry:accept') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => inquiryService.accept(inquiryId), '已接单，进入报价')}
          >
            接单
          </Button>
        )}
        {status === 'ASSIGNED' && access.canRead('inquiry:forward') && (
          <Button loading={busy} onClick={() => void run(() => inquiryService.forward(inquiryId), '已转派')}>
            转派
          </Button>
        )}
        {access.canRead('inquiry:compute') && (
          <Button onClick={openTrial}>试算报价</Button>
        )}
        {(status === 'QUOTING' || status === 'QUOTED') && access.canRead('quotation:create') && (
          <Button type="primary" onClick={() => nav(`/quotation/quotations?inquiryId=${inquiryId}`)}>
            去创建报价
          </Button>
        )}
      </Space>

      <Descriptions title="询价单" bordered column={3} size="small">
        <Descriptions.Item label="询价号">{data?.inquiryNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="客户 ID">{data?.customerId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="起运港">{data?.originPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="目的港">{data?.destPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETD">{data?.etd ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="货好日期">{data?.cargoReadyDate ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="SLA 到期">{data?.slaDueAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="已响应时间">{data?.respondedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="负责销售 ID">{data?.assignedSalesId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="加急">{data?.urgentFlag ? '是' : '否'}</Descriptions.Item>
        <Descriptions.Item label="备注">{data?.remark ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<InquiryCargoView>
          rowKey={(r) => String(r.id ?? Math.random())}
          size="small"
          columns={cargoColumns}
          dataSource={data?.cargo ?? []}
          pagination={false}
          locale={{ emptyText: '暂无货物明细' }}
        />
      </div>

      <Modal
        title="指派销售"
        open={assignOpen}
        onCancel={() => setAssignOpen(false)}
        onOk={() => void submitAssign()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={assignForm} name="quotationInquiryAssign" layout="vertical" preserve={false}>
          <Form.Item
            name="salesId"
            label="销售 ID"
            rules={[{ required: true, message: '请填写销售 ID' }]}
          >
            <InputNumber min={1} style={{ width: 200 }} />
          </Form.Item>
        </Form>
      </Modal>

      <Drawer
        title="报价试算"
        width={900}
        open={trialOpen}
        onClose={() => setTrialOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={trialLoading} onClick={() => void runTrial()}>
            开始试算
          </Button>
        }
      >
        <Form form={trialForm} name="quotationTrial" layout="vertical" preserve={false}>
          <Space wrap align="start">
            <Form.Item name="currencyCode" label="币种" style={{ width: 160 }}>
              <Select options={TRIAL_CURRENCY_OPTIONS} />
            </Form.Item>
            <Form.Item name="discountAmount" label="折扣金额" style={{ width: 180 }}>
              <InputNumber min={0} style={{ width: '100%' }} />
            </Form.Item>
          </Space>
          <Form.List name="feeRules">
            {(fields, { add, remove }) => (
              <div>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" wrap>
                    <Form.Item name={[field.name, 'feeType']} label="费用类型">
                      <Input placeholder="OCEAN_FREIGHT" style={{ width: 150 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'feeName']} label="费用名称">
                      <Input placeholder="海运费" style={{ width: 120 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'feeCategory']} label="类别">
                      <Input placeholder="BASE" style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'calcBasis']} label="计费基准">
                      <Input placeholder="TICKET / CONTAINER" style={{ width: 130 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'unitPrice']} label="售价">
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'costUnitPrice']} label="成本单价">
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'currencyCode']} label="币种">
                      <Input placeholder="CNY" style={{ width: 80 }} />
                    </Form.Item>
                    <Button type="link" danger onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </Space>
                ))}
                <Button type="dashed" onClick={() => add({ calcBasis: 'TICKET' })}>
                  添加覆盖价目行
                </Button>
              </div>
            )}
          </Form.List>
        </Form>

        {trialResult && (
          <div style={{ marginTop: 16 }}>
            <Descriptions title="试算结果" bordered column={2} size="small">
              <Descriptions.Item label="小计">{fmtAmount(trialResult.subtotalAmount)}</Descriptions.Item>
              <Descriptions.Item label="折扣">{fmtAmount(trialResult.discountAmount)}</Descriptions.Item>
              <Descriptions.Item label="总额">{fmtAmount(trialResult.totalAmount)}</Descriptions.Item>
              <Descriptions.Item label="成本合计">{fmtAmount(trialResult.costTotal)}</Descriptions.Item>
              <Descriptions.Item label="毛利">{fmtAmount(trialResult.grossProfit)}</Descriptions.Item>
              <Descriptions.Item label="毛利率">{fmtRatioPct(trialResult.grossMarginPct)}</Descriptions.Item>
              <Descriptions.Item label="价目来源">{trialResult.rateSource ?? '—'}</Descriptions.Item>
              <Descriptions.Item label="审批提示">
                <Tag color={trialResult.needsApproval ? 'orange' : 'green'}>
                  {trialResult.needsApproval ? '需主管审批' : '无需审批'}
                </Tag>
              </Descriptions.Item>
            </Descriptions>
            <Table<QuotationComputeLine>
              rowKey={(r, i) => `${r.feeType ?? 'line'}-${i ?? 0}`}
              size="small"
              columns={trialColumns}
              dataSource={trialResult.lines ?? []}
              pagination={false}
              locale={{ emptyText: '暂无试算费用行' }}
            />
          </div>
        )}
      </Drawer>
    </div>
  );
}
