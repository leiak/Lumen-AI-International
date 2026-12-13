/**
 * Lumen Admin — 采购供应商列表（Iteration 4.21, T3）.
 *
 * 对应后端 `/api/v1/procurement/suppliers`（4.20 交付的 6 表之一）。
 * 交互：按状态过滤 → 新建（抽屉）→ 启用/停用；无独立详情页（字段少，全在列表里）。
 * 权限：列表 `purchase:view`；新建/启停用 `purchase:supplier`。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Drawer, Form, Input, Select, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { purchaseSupplierService } from '@/services/procurement/supplier';
import type { CreateSupplierPayload, PurchaseSupplierView } from '@/services/procurement/supplier';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  ACTIVE: { text: '生效中', color: 'green' },
  INACTIVE: { text: '已停用', color: 'default' },
};

const CATEGORY_OPTIONS = [
  { value: 'FREIGHT', label: '运力' },
  { value: 'PACKAGING', label: '包装耗材' },
  { value: 'EQUIPMENT', label: '设备' },
  { value: 'SERVICE', label: '服务' },
  { value: 'OTHER', label: '其他' },
];

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function SupplierListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<CreateSupplierPayload>();

  const canManage = access.canRead('purchase:supplier');

  const toggleStatus = async (row: PurchaseSupplierView) => {
    const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    try {
      await purchaseSupplierService.changeStatus(row.id, next);
      message.success(next === 'ACTIVE' ? '已启用' : '已停用');
      actionRef.current?.reload();
    } catch {
      // 拦截器已弹错误通知，这里只保证不再重复提示
    }
  };

  const submitCreate = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      await purchaseSupplierService.create(values);
      message.success('供应商已创建');
      setDrawerOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 错误已由拦截器提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<PurchaseSupplierView>[] = [
    { title: '供应商编号', dataIndex: 'supplierNo', width: 180, hideInSearch: true },
    { title: '名称', dataIndex: 'name', width: 220 },
    {
      title: '类别',
      dataIndex: 'category',
      width: 110,
      hideInSearch: true,
      render: (_, r) => CATEGORY_OPTIONS.find((o) => o.value === r.category)?.label ?? r.category ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.status),
    },
    { title: '联系人', dataIndex: 'contactName', width: 120, hideInSearch: true, render: (_, r) => r.contactName ?? '—' },
    { title: '联系电话', dataIndex: 'contactPhone', width: 140, hideInSearch: true, render: (_, r) => r.contactPhone ?? '—' },
    { title: '账期', dataIndex: 'paymentTerms', width: 100, hideInSearch: true, render: (_, r) => r.paymentTerms ?? '—' },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) =>
        canManage
          ? [
              <Button key="toggle" type="link" size="small" onClick={() => void toggleStatus(row)}>
                {row.status === 'ACTIVE' ? '停用' : '启用'}
              </Button>,
            ]
          : [],
    },
  ];

  return (
    <>
      <ProTable<PurchaseSupplierView>
        headerTitle="供应商列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const rows = await purchaseSupplierService.list(params.status as string | undefined);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() =>
          canManage
            ? [
                <Button key="add" type="primary" onClick={() => setDrawerOpen(true)}>
                  新建供应商
                </Button>,
              ]
            : []
        }
      />

      <Drawer
        title="新建供应商"
        width={480}
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submitCreate()}>
            保存
          </Button>
        }
      >
        <Form form={form} name="procurementSupplierCreate" layout="vertical" preserve={false}>
          <Form.Item name="code" label="外部编码">
            <Input placeholder="留空则按 SUP 规则自动编号" />
          </Form.Item>
          <Form.Item name="name" label="供应商名称" rules={[{ required: true, message: '请填写供应商名称' }]}>
            <Input placeholder="如：宁波远洋供应链" />
          </Form.Item>
          <Form.Item name="category" label="类别">
            <Select options={CATEGORY_OPTIONS} allowClear placeholder="选择类别" />
          </Form.Item>
          <Form.Item name="contactName" label="联系人">
            <Input />
          </Form.Item>
          <Form.Item name="contactPhone" label="联系电话">
            <Input />
          </Form.Item>
          <Form.Item name="email" label="邮箱">
            <Input />
          </Form.Item>
          <Form.Item name="paymentTerms" label="账期">
            <Input placeholder="如：NET30" />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Drawer>
    </>
  );
}
