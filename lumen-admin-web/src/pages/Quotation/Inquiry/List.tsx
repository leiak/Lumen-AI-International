/**
 * Lumen Admin — 询价列表（Iteration 4.22, T3）.
 *
 * 对应后端 `/api/v1/inquiries`（`InquiryController`），状态机 INQUIRY。
 * 列表只负责「看 + 新建 + 进详情」；指派/接单/转派/撤回都在详情页做，
 * 因为这些动作对状态有严格要求（V46 的 14 条 transition）。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, DatePicker, Drawer, Form, Input, InputNumber, Select, Switch, Tag } from 'antd';
import type { Dayjs } from 'dayjs';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { inquiryService } from '@/services/quotation/inquiry';
import type { CreateInquiryPayload, InquiryView } from '@/services/quotation/inquiry';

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

const TYPE_OPTIONS = [
  { value: 'FCL', label: '整箱 FCL' },
  { value: 'LCL', label: '拼箱 LCL' },
  { value: 'AIR', label: '空运 AIR' },
];

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

function portText(row: InquiryView) {
  const o = row.originPort ?? '—';
  const d = row.destPort ?? '—';
  return `${o} → ${d}`;
}

/** 抽屉表单值 → 后端 `CreateRequest`（日期由 dayjs 转 `YYYY-MM-DD`）。 */
function toPayload(values: Record<string, unknown>): CreateInquiryPayload {
  const fmt = (v: unknown) => (v ? (v as Dayjs).format('YYYY-MM-DD') : undefined);
  const cargo = (values.cargo as Record<string, unknown>[] | undefined) ?? [];
  return {
    type: values.type as string | undefined,
    customerId: values.customerId as number | undefined,
    originPort: values.originPort as string | undefined,
    destPort: values.destPort as string | undefined,
    etd: fmt(values.etd),
    cargoReadyDate: fmt(values.cargoReadyDate),
    urgentFlag: Boolean(values.urgentFlag),
    remark: values.remark as string | undefined,
    cargo: cargo
      .filter((c) => c && c.cargoNameCn)
      .map((c) => ({
        cargoNameCn: c.cargoNameCn as string,
        pkgType: c.pkgType as string | undefined,
        qty: c.qty === undefined || c.qty === '' ? undefined : Number(c.qty),
        weightKg: c.weightKg === undefined || c.weightKg === '' ? undefined : Number(c.weightKg),
      })),
  };
}

export default function InquiryListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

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
      const blob = await inquiryService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `询价单.${format}`;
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

  const columns: ProColumns<InquiryView>[] = [
    { title: '询价号', dataIndex: 'inquiryNo', width: 180, hideInSearch: true },
    {
      title: '客户 ID',
      dataIndex: 'customerId',
      width: 110,
      valueType: 'digit',
    },
    { title: '航线', dataIndex: 'originPort', width: 160, hideInSearch: true, render: (_, r) => portText(r) },
    { title: 'ETD', dataIndex: 'etd', width: 120, hideInSearch: true, render: (_, r) => r.etd ?? '—' },
    {
      title: '状态',
      dataIndex: 'inquiryStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.inquiryStatus),
    },
    {
      title: '加急',
      dataIndex: 'urgentFlag',
      width: 80,
      hideInSearch: true,
      render: (_, r) => (r.urgentFlag ? <Tag color="red">加急</Tag> : '—'),
    },
    {
      title: 'SLA 到期',
      dataIndex: 'slaDueAt',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.slaDueAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 90,
      render: (_, row) => [
        <Button key="detail" type="link" size="small" onClick={() => nav(`/quotation/inquiries/${row.id}`)}>
          详情
        </Button>,
      ],
    },
  ];

  const openDrawer = () => {
    form.resetFields();
    form.setFieldsValue({ type: 'FCL', cargo: [{}] });
    setDrawerOpen(true);
  };

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await inquiryService.create(toPayload(values));
      message.success('询价已创建');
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
      <ProTable<InquiryView>
        headerTitle="询价列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          // 列的 dataIndex 是 inquiryStatus，后端 query 参数叫 status —— 这里改名。
          const query = {
            status: params.inquiryStatus as string | undefined,
            customerId: params.customerId ? Number(params.customerId) : undefined,
          };
          setCurrentQuery(query);
          const rows = await inquiryService.list(query.status, query.customerId);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('inquiry:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('inquiry:create')) {
            tools.push(
              <Button key="create" type="primary" onClick={openDrawer}>
                新建询价
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建询价"
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        width={720}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submit()}>
            保存
          </Button>
        }
      >
        {/* Form 必须给 name：否则输入项 id 与 ProTable 搜索框重名，label[for] 会解析到搜索框 */}
        <Form form={form} name="quotationInquiryCreate" layout="vertical" preserve={false}>
          <Form.Item name="type" label="业务类型">
            <Select options={TYPE_OPTIONS} style={{ width: 200 }} />
          </Form.Item>
          {/* 标签故意不用「客户 ID」：ProTable 搜索列同名会让 label[for] 撞到搜索框，
              也会让测试的 getByLabelText 命中两个节点。 */}
          <Form.Item
            name="customerId"
            label="客户"
            rules={[{ required: true, message: '请填写客户 ID' }]}
          >
            <InputNumber min={1} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="originPort" label="起运港" rules={[{ required: true, message: '请填写起运港' }]}>
            <Input style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="destPort" label="目的港" rules={[{ required: true, message: '请填写目的港' }]}>
            <Input style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="etd" label="ETD">
            <DatePicker style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="cargoReadyDate" label="货好日期">
            <DatePicker style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="urgentFlag" label="加急" valuePropName="checked">
            <Switch />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} />
          </Form.Item>

          <div style={{ marginBottom: 8, fontWeight: 600 }}>货物明细</div>
          <Form.List name="cargo">
            {(fields, { add, remove }) => (
              <>
                {fields.map((field) => (
                  <div key={field.key} style={{ display: 'flex', gap: 8, marginBottom: 8 }}>
                    <Form.Item name={[field.name, 'cargoNameCn']} label="品名" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 160 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'pkgType']} label="包装" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'qty']} label="数量" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'weightKg']} label="重量(KG)" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 120 }} />
                    </Form.Item>
                    <Button type="link" danger onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </div>
                ))}
                <Button type="dashed" onClick={() => add({})} block>
                  + 添加货物
                </Button>
              </>
            )}
          </Form.List>
        </Form>
      </Drawer>
    </>
  );
}
