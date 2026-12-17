/**
 * Lumen Admin — 报关单列表（Iteration 4.23, T5）.
 *
 * 对应后端 `GET /api/v1/customs/declarations?status=&orderId=`（4.23-T1 补的列表端点，
 * 此前只有 `GET /customs/declarations/orders/{orderId}`）。
 * 新建走 `POST /customs/declarations`，后端注解 `customs:create`，且 `items` 强制非空
 * （`CustomsDeclarationServiceImpl` 建单时落 DRAFT + docStatus=MISSING）。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import {
  App,
  Button,
  Col,
  Drawer,
  Form,
  Input,
  InputNumber,
  Row,
  Select,
  Space,
  Tag,
  Typography,
} from 'antd';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { customsService } from '@/services/customs/customs';
import type {
  CustomsCreatePayload,
  CustomsDeclarationView,
  CustomsExportFormat,
  CustomsQuery,
} from '@/services/customs/customs';

/** 后端 `declarationType` 无枚举校验，建单缺省写 EXPORT。 */
export const DECLARATION_TYPE_LABEL: Record<string, string> = {
  EXPORT: '出口',
  IMPORT: '进口',
  TRANSIT: '过境',
};

export const DECLARATION_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_DECLARE: { text: '待申报', color: 'processing' },
  DECLARED: { text: '已申报', color: 'blue' },
  INSPECTING: { text: '查验中', color: 'orange' },
  INSPECTION_EXCEPTION: { text: '查验异常', color: 'volcano' },
  RELEASED: { text: '已放行', color: 'green' },
  REJECTED: { text: '已退单', color: 'red' },
  CANCELLED: { text: '已退关', color: 'default' },
  CLOSED: { text: '已结关', color: 'green' },
  VOIDED: { text: '已作废', color: 'default' },
  RETURNED: { text: '已退回', color: 'gold' },
};

export const DOC_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  MISSING: { text: '缺失', color: 'red' },
  PENDING: { text: '待核', color: 'gold' },
  COMPLETE: { text: '齐备', color: 'green' },
  VERIFIED: { text: '已核', color: 'green' },
};

/** 金额统一两位小数；用固定格式而非 `toLocaleString`（后者随 locale 变化，测试与展示都不稳）。 */
export function money(v?: number | string | null): string {
  if (v === undefined || v === null || v === '') return '—';
  const n = Number(v);
  return Number.isFinite(n) ? n.toFixed(2) : String(v);
}

export default function CustomsListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [open, setOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [exporting, setExporting] = useState<CustomsExportFormat | null>(null);
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<CustomsQuery>({});
  const [form] = Form.useForm<CustomsCreatePayload>();

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.28）。 */
  const doExport = async (format: CustomsExportFormat) => {
    setExporting(format);
    try {
      const blob = await customsService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `报关单.${format}`;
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

  const columns: ProColumns<CustomsDeclarationView>[] = [
    { title: '报关单号', dataIndex: 'declarationNo', width: 180, hideInSearch: true },
    { title: '海关编号', dataIndex: 'customsNo', width: 160, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, valueType: 'digit' },
    {
      title: '类型',
      dataIndex: 'declarationType',
      width: 100,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(DECLARATION_TYPE_LABEL).map(([value, label]) => ({
          value,
          label,
        })),
      },
      render: (_, r) =>
        DECLARATION_TYPE_LABEL[r.declarationType ?? ''] ?? (r.declarationType ?? '—'),
    },
    {
      title: '状态',
      dataIndex: 'declarationStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(DECLARATION_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m =
          DECLARATION_STATUS_LABEL[r.declarationStatus ?? ''] ?? {
            text: r.declarationStatus ?? '—',
            color: 'default',
          };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '申报金额',
      dataIndex: 'totalDeclValue',
      width: 130,
      hideInSearch: true,
      align: 'right',
      render: (_, r) => money(r.totalDeclValue),
    },
    {
      title: '税费',
      dataIndex: 'totalTax',
      width: 110,
      hideInSearch: true,
      align: 'right',
      render: (_, r) => money(r.totalTax),
    },
    {
      title: '单证',
      dataIndex: 'docStatus',
      width: 90,
      hideInSearch: true,
      render: (_, r) => {
        const m = DOC_STATUS_LABEL[r.docStatus ?? ''] ?? {
          text: r.docStatus ?? '—',
          color: 'default',
        };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '申报时间',
      dataIndex: 'declareAt',
      width: 180,
      hideInSearch: true,
      render: (_, r) => r.declareAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => [
        <Typography.Link key="detail" onClick={() => nav(`/customs/declarations/${row.id}`)}>
          详情
        </Typography.Link>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    const items = (values.items ?? []).filter((i) => i && (i.cargoNameCn || i.hsCode));
    setSaving(true);
    try {
      await customsService.create({ ...values, items });
      message.success('报关单已建单');
      setOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <ProTable<CustomsDeclarationView>
        headerTitle="报关单列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const query: CustomsQuery = {
            status: params.declarationStatus as string | undefined,
            orderId:
              params.orderId === undefined || params.orderId === ''
                ? undefined
                : Number(params.orderId),
          };
          setCurrentQuery(query);
          const rows = await customsService.list(query);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('customs:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('customs:create')) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setOpen(true)}>
                新建报关单
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建报关单"
        width={720}
        open={open}
        onClose={() => setOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submit()}>
            保存
          </Button>
        }
      >
        <Form
          form={form}
          name="customsCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ declarationType: 'EXPORT', currencyCode: 'CNY', items: [{}] }}
        >
          <Row gutter={12}>
            <Col span={8}>
              {/* 标签不用「委托单 ID」：ProTable 搜索列同名会让 label[for] 撞到搜索框，
                  也会让测试的 getByLabelText 命中两个节点（4.22 询价页同款处理）。 */}
              <Form.Item
                name="orderId"
                label="关联委托单"
                rules={[{ required: true, message: '请填写委托单 ID' }]}
              >
                <InputNumber min={1} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
            <Col span={8}>
              <Form.Item name="declarationType" label="报关类型" rules={[{ required: true }]}>
                <Select
                  options={Object.entries(DECLARATION_TYPE_LABEL).map(([value, label]) => ({
                    value,
                    label,
                  }))}
                />
              </Form.Item>
            </Col>
            <Col span={8}>
              <Form.Item name="blNo" label="提单号">
                <Input />
              </Form.Item>
            </Col>
            <Col span={8}>
              <Form.Item name="currencyCode" label="币种" rules={[{ required: true }]}>
                <Input />
              </Form.Item>
            </Col>
            <Col span={8}>
              <Form.Item name="totalDeclValue" label="申报总价">
                <InputNumber min={0} style={{ width: '100%' }} />
              </Form.Item>
            </Col>
          </Row>

          <Form.List name="items">
            {(fields, { add, remove }) => (
              <div>
                {fields.map((field) => (
                  <Space
                    key={field.key}
                    align="baseline"
                    style={{ display: 'flex', marginBottom: 8, flexWrap: 'wrap' }}
                  >
                    <Form.Item
                      name={[field.name, 'hsCode']}
                      label="HS 编码"
                      style={{ marginBottom: 0 }}
                    >
                      <Input style={{ width: 130 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'cargoNameCn']}
                      label="货名（中文）"
                      style={{ marginBottom: 0 }}
                      rules={[{ required: true, message: '请填写货名' }]}
                    >
                      <Input style={{ width: 180 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'qty']} label="数量" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'unit']} label="单位" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 70 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'totalValue']}
                      label="货值"
                      style={{ marginBottom: 0 }}
                    >
                      <InputNumber min={0} style={{ width: 120 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'docNo']}
                      label="单证号"
                      style={{ marginBottom: 0 }}
                    >
                      <Input style={{ width: 130 }} />
                    </Form.Item>
                    {fields.length > 1 && (
                      <Button type="link" danger onClick={() => remove(field.name)}>
                        删除
                      </Button>
                    )}
                  </Space>
                ))}
                <Button type="dashed" block onClick={() => add({})}>
                  添加明细
                </Button>
              </div>
            )}
          </Form.List>
        </Form>
      </Drawer>
    </>
  );
}
