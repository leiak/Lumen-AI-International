/**
 * Lumen Admin — 采购申请列表（Iteration 4.21, T4）.
 *
 * 对应后端 `/api/v1/procurement/requests`；状态机 PURCHASE_REQUEST：
 * DRAFT → PENDING_APPROVAL → APPROVED / REJECTED → CONVERTED。
 * 交互：按状态过滤 → 新建（抽屉 + 明细行）→ 详情页做审批与转单。
 * 权限：列表 `purchase:view`；新建 `purchase:request`。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Drawer, Form, Input, InputNumber, Select, Space, Tag } from 'antd';
import { useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { purchaseRequestService } from '@/services/procurement/request';
import type { PurchaseRequestView } from '@/services/procurement/request';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_APPROVAL: { text: '待审批', color: 'orange' },
  APPROVED: { text: '已批准', color: 'green' },
  REJECTED: { text: '已驳回', color: 'red' },
  CONVERTED: { text: '已转单', color: 'blue' },
};

const REQ_TYPE_OPTIONS = [
  { value: 'SPOT', label: '现货采购' },
  { value: 'FRAMEWORK', label: '框架采购' },
  { value: 'URGENT', label: '紧急采购' },
];

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function RequestListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const nav = useNavigate();
  const { message } = App.useApp();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const canCreate = access.canRead('purchase:request');

  const submitCreate = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await purchaseRequestService.create({
        requestId: values.requestId,
        reqType: values.reqType,
        budgetAmount: values.budgetAmount === undefined ? undefined : Number(values.budgetAmount),
        currencyCode: values.currencyCode,
        remark: values.remark,
        items: (values.items ?? []).map((it: Record<string, unknown>) => ({
          sku: String(it.sku ?? ''),
          itemName: it.itemName ? String(it.itemName) : undefined,
          qty: Number(it.qty ?? 0),
          unitPrice: it.unitPrice === undefined || it.unitPrice === '' ? undefined : Number(it.unitPrice),
          uom: it.uom ? String(it.uom) : undefined,
        })),
      });
      message.success('采购申请已创建');
      setDrawerOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<PurchaseRequestView>[] = [
    { title: '申请单号', dataIndex: 'prNo', width: 180, hideInSearch: true },
    { title: '来源单号', dataIndex: 'requestId', width: 180, hideInSearch: true },
    {
      title: '类型',
      dataIndex: 'reqType',
      width: 110,
      hideInSearch: true,
      render: (_, r) => REQ_TYPE_OPTIONS.find((o) => o.value === r.reqType)?.label ?? r.reqType ?? '—',
    },
    {
      title: '申请金额',
      dataIndex: 'totalAmount',
      width: 130,
      hideInSearch: true,
      render: (_, r) => amountText(r.totalAmount),
    },
    {
      title: '预算',
      dataIndex: 'budgetAmount',
      width: 130,
      hideInSearch: true,
      render: (_, r) => amountText(r.budgetAmount),
    },
    {
      title: '状态',
      dataIndex: 'requestStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.requestStatus),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 90,
      render: (_, row) => [
        <Button key="detail" type="link" size="small" onClick={() => nav(`/procurement/requests/${row.id}`)}>
          详情
        </Button>,
      ],
    },
  ];

  return (
    <>
      <ProTable<PurchaseRequestView>
        headerTitle="采购申请列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          // 列的 dataIndex 是 requestStatus，后端 query 参数叫 status —— 这里改名。
          const rows = await purchaseRequestService.list(params.requestStatus as string | undefined);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() =>
          canCreate
            ? [
                <Button key="add" type="primary" onClick={() => setDrawerOpen(true)}>
                  新建申请
                </Button>,
              ]
            : []
        }
      />

      <Drawer
        title="新建采购申请"
        width={720}
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submitCreate()}>
            保存
          </Button>
        }
      >
        <Form
          form={form}
          name="procurementRequestCreate"
          layout="vertical"
          preserve={false}
          initialValues={{ currencyCode: 'CNY', reqType: 'SPOT', items: [{}] }}
        >
          <Form.Item
            name="requestId"
            label="申请单号（幂等键）"
            rules={[{ required: true, message: '请填写申请单号' }]}
          >
            <Input placeholder="同一 requestId 重复提交不会重复建单" />
          </Form.Item>
          <Form.Item name="reqType" label="采购类型" rules={[{ required: true }]}>
            <Select options={REQ_TYPE_OPTIONS} />
          </Form.Item>
          <Form.Item name="budgetAmount" label="预算金额">
            <InputNumber min={0} precision={2} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="currencyCode" label="币种" rules={[{ required: true }]}>
            <Select
              options={[
                { value: 'CNY', label: 'CNY' },
                { value: 'USD', label: 'USD' },
                { value: 'EUR', label: 'EUR' },
              ]}
            />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} />
          </Form.Item>

          <Form.List name="items">
            {(fields, { add, remove }) => (
              <div>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" style={{ display: 'flex', marginBottom: 8 }}>
                    <Form.Item
                      name={[field.name, 'sku']}
                      label="SKU"
                      rules={[{ required: true, message: '请填写 SKU' }]}
                      style={{ marginBottom: 0 }}
                    >
                      <Input placeholder="SKU-1" style={{ width: 140 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'itemName']} label="品名" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 140 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'qty']}
                      label="数量"
                      rules={[{ required: true, message: '请填写数量' }]}
                      style={{ marginBottom: 0 }}
                    >
                      <InputNumber min={0} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'unitPrice']} label="单价" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} precision={2} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'uom']} label="单位" style={{ marginBottom: 0 }}>
                      <Input placeholder="PCS" style={{ width: 80 }} />
                    </Form.Item>
                    <Button type="link" danger size="small" onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </Space>
                ))}
                <Button type="dashed" block onClick={() => add({})}>
                  添加明细行
                </Button>
              </div>
            )}
          </Form.List>
        </Form>
      </Drawer>
    </>
  );
}
