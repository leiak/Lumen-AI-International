/**
 * Lumen Admin — 报价列表（Iteration 4.22, T4）.
 *
 * 对应后端 `/api/v1/quotations`（`QuotationController`）。报价是双轨：
 * `quotationStatus`（业务轨）与 `approvalStatus`（审批轨），列表两列都展示。
 *
 * 新建入口支持深链：询价详情「去创建报价」跳 `?inquiryId=5`，进来即打开抽屉并预填。
 * 费用行本切片不手工编辑 —— 后端 `createDraft` 会按价目库自动装载（`feeRules` 可选）。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Drawer, Form, Input, InputNumber, Select, Tag } from 'antd';
import { useEffect, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { quotationService } from '@/services/quotation/quotation';
import type { CreateQuotationDraftPayload, QuotationView } from '@/services/quotation/quotation';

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

const CURRENCY_OPTIONS = [
  { value: 'CNY', label: 'CNY 人民币' },
  { value: 'USD', label: 'USD 美元' },
  { value: 'EUR', label: 'EUR 欧元' },
];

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

export default function QuotationListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();
  const [searchParams] = useSearchParams();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<{ status?: string; customerId?: number }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.30）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await quotationService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `报价单.${format}`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      message.success('已开始下载');
    } catch {
      /* 拦截器已提示 */
    } finally {
      setExporting(null);
    }
  };

  const openDrawer = (inquiryId?: number) => {
    form.resetFields();
    form.setFieldsValue({ currencyCode: 'CNY', validDays: 7, inquiryId });
    setDrawerOpen(true);
  };

  // 深链：/quotation/quotations?inquiryId=5 —— 询价详情点了「去创建报价」。
  const deepLinkInquiryId = Number(searchParams.get('inquiryId'));
  useEffect(() => {
    if (!Number.isFinite(deepLinkInquiryId) || deepLinkInquiryId <= 0) return;
    if (!access.canRead('quotation:create')) return;
    openDrawer(deepLinkInquiryId);
    // 只在首次带参数进入时触发，不随 access 变化反复弹窗
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [deepLinkInquiryId]);

  const columns: ProColumns<QuotationView>[] = [
    { title: '报价单号', dataIndex: 'quotationNo', width: 180, hideInSearch: true },
    { title: '询价 ID', dataIndex: 'inquiryId', width: 110, hideInSearch: true, render: (_, r) => r.inquiryId ?? '—' },
    { title: '客户 ID', dataIndex: 'customerId', width: 110, valueType: 'digit' },
    {
      title: '报价总额',
      dataIndex: 'totalAmount',
      width: 140,
      hideInSearch: true,
      render: (_, r) => `${amountText(r.totalAmount)} ${r.currencyCode ?? ''}`.trim(),
    },
    {
      title: '毛利',
      dataIndex: 'grossProfit',
      width: 120,
      hideInSearch: true,
      render: (_, r) => amountText(r.grossProfit),
    },
    {
      title: '毛利率',
      dataIndex: 'grossMarginPct',
      width: 100,
      hideInSearch: true,
      render: (_, r) => pctText(r.grossMarginPct),
    },
    {
      title: '状态',
      dataIndex: 'quotationStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.quotationStatus),
    },
    {
      title: '审批',
      dataIndex: 'approvalStatus',
      width: 110,
      hideInSearch: true,
      render: (_, r) => statusTag(r.approvalStatus),
    },
    {
      title: '有效期至',
      dataIndex: 'validUntil',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.validUntil ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 90,
      render: (_, row) => [
        <Button key="detail" type="link" size="small" onClick={() => nav(`/quotation/quotations/${row.id}`)}>
          详情
        </Button>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    const payload: CreateQuotationDraftPayload = {
      inquiryId: Number(values.inquiryId),
      title: values.title as string | undefined,
      currencyCode: values.currencyCode as string | undefined,
      validDays: values.validDays === undefined ? undefined : Number(values.validDays),
      discountAmount:
        values.discountAmount === undefined || values.discountAmount === ''
          ? undefined
          : Number(values.discountAmount),
    };
    setSaving(true);
    try {
      await quotationService.createDraft(payload);
      message.success('报价草稿已创建');
      setDrawerOpen(false);
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <ProTable<QuotationView>
        headerTitle="报价列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const query = {
            status: params.quotationStatus as string | undefined,
            customerId: params.customerId ? Number(params.customerId) : undefined,
          };
          setCurrentQuery(query);
          const rows = await quotationService.list(query.status, query.customerId);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('quotation:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('quotation:create')) {
            tools.push(
              <Button key="create" type="primary" onClick={() => openDrawer()}>
                新建报价
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建报价草稿"
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        width={560}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submit()}>
            保存
          </Button>
        }
      >
        {/* Form 的 name 前缀：避免输入项 id 与 ProTable 搜索框重名 */}
        <Form form={form} name="quotationDraftCreate" layout="vertical" preserve={false}>
          <Form.Item
            name="inquiryId"
            label="询价 ID"
            rules={[{ required: true, message: '请填写询价 ID' }]}
          >
            <InputNumber min={1} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="title" label="标题">
            <Input />
          </Form.Item>
          <Form.Item name="currencyCode" label="币种">
            <Select options={CURRENCY_OPTIONS} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="validDays" label="有效期（天）">
            <InputNumber min={1} max={365} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="discountAmount" label="折扣金额">
            <InputNumber min={0} style={{ width: 200 }} />
          </Form.Item>
          <div style={{ color: '#888' }}>
            费用行由后端按价目库自动装载；本页不手工编辑费用明细。
          </div>
        </Form>
      </Drawer>
    </>
  );
}
