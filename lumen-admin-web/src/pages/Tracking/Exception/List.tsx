/**
 * Lumen Admin — 异常列表（Iteration 4.23, T4）.
 *
 * 对应后端 `GET /api/v1/exceptions`（4.23-T1 补的列表端点）。
 * 新建入口走 `POST /exceptions`，后端注解是 `exception:assign`
 * （规律是「受理/登记异常都归 assign」），前端门禁与之一致。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Drawer, Form, Input, InputNumber, Select, Tag, Typography } from 'antd';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { exceptionService } from '@/services/tracking/exception';
import type { ExceptionCreatePayload, ExceptionView } from '@/services/tracking/exception';

export const EXCEPTION_TYPE_LABEL: Record<string, string> = {
  DELAY: '延误',
  DAMAGE: '货损',
  DETAINED: '扣关',
  INSPECTION: '查验',
  DANGEROUS: '危险品',
  EXCEPTION: '其他异常',
};

export const SEVERITY_LABEL: Record<string, { text: string; color: string }> = {
  HIGH: { text: '高', color: 'red' },
  MEDIUM: { text: '中', color: 'orange' },
  LOW: { text: '低', color: 'default' },
};

export const EXCEPTION_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待处理', color: 'default' },
  PROCESSING: { text: '处理中', color: 'processing' },
  ESCALATED: { text: '已升级', color: 'volcano' },
  TICKETED: { text: '已转工单', color: 'purple' },
  RESOLVED: { text: '已解决', color: 'green' },
  CLOSED: { text: '已关闭', color: 'default' },
  REOPENED: { text: '已重开', color: 'gold' },
};

export const RESPONSIBLE_PARTY_LABEL: Record<string, string> = {
  CARRIER: '承运人',
  CUSTOMS: '海关',
  PORT: '港口',
  CUSTOMER: '客户',
};

export default function ExceptionListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [open, setOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<ExceptionCreatePayload>();
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<{ status?: string; severity?: string }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.34）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await exceptionService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `异常单.${format}`;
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

  const columns: ProColumns<ExceptionView>[] = [
    { title: '异常号', dataIndex: 'exceptionNo', width: 190, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 110, valueType: 'digit' },
    {
      title: '类型',
      dataIndex: 'exceptionType',
      width: 110,
      hideInSearch: true,
      render: (_, r) => EXCEPTION_TYPE_LABEL[r.exceptionType ?? ''] ?? (r.exceptionType ?? '—'),
    },
    {
      title: '等级',
      dataIndex: 'severity',
      width: 90,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(SEVERITY_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m = SEVERITY_LABEL[r.severity ?? ''] ?? { text: r.severity ?? '—', color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(EXCEPTION_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => {
        const m =
          EXCEPTION_STATUS_LABEL[r.status ?? ''] ?? { text: r.status ?? '—', color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '升级层级',
      dataIndex: 'escalatedLevel',
      width: 100,
      hideInSearch: true,
      render: (_, r) => `L${r.escalatedLevel ?? 0}`,
    },
    {
      title: '解决时限',
      dataIndex: 'slaResolveAt',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.slaResolveAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) => [
        <Typography.Link key="detail" onClick={() => nav(`/tracking/exceptions/${row.id}`)}>
          详情
        </Typography.Link>,
      ],
    },
  ];

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await exceptionService.create(values);
      message.success('异常已登记');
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
      <ProTable<ExceptionView>
        headerTitle="异常列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          // 列 dataIndex 与后端 query 参数同名（status / severity）。
          const query = {
            status: params.status as string | undefined,
            severity: params.severity as string | undefined,
          };
          setCurrentQuery(query);
          const rows = await exceptionService.list(query);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead('exception:view')) {
            tools.push(
              <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
                导出 Excel
              </Button>,
              <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
                导出 PDF
              </Button>,
            );
          }
          if (access.canRead('exception:assign')) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setOpen(true)}>
                新建异常
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="登记异常"
        width={480}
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
          name="exceptionCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ exceptionType: 'DELAY', severity: 'MEDIUM' }}
        >
          <Form.Item
            name="orderId"
            label="委托单 ID"
            rules={[{ required: true, message: '请填写委托单 ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="exceptionType" label="异常类型" rules={[{ required: true }]}>
            <Select
              options={Object.entries(EXCEPTION_TYPE_LABEL).map(([value, label]) => ({
                value,
                label,
              }))}
            />
          </Form.Item>
          <Form.Item name="severity" label="严重等级" rules={[{ required: true }]}>
            <Select
              options={Object.entries(SEVERITY_LABEL).map(([value, { text }]) => ({
                value,
                label: text,
              }))}
            />
          </Form.Item>
          <Form.Item name="description" label="异常描述" rules={[{ required: true, message: '请填写描述' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
          <Form.Item name="responsibleParty" label="责任方">
            <Select
              allowClear
              options={Object.entries(RESPONSIBLE_PARTY_LABEL).map(([value, label]) => ({
                value,
                label,
              }))}
            />
          </Form.Item>
        </Form>
      </Drawer>
    </>
  );
}
