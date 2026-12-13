/**
 * Lumen Admin — 采购合同列表（Iteration 4.21, T3）.
 *
 * 对应后端 `/api/v1/procurement/contracts`；状态机 PURCHASE_CONTRACT：
 * DRAFT → ACTIVE → EXPIRED，DRAFT/ACTIVE 可 VOID。
 * 交互：按供应商过滤 → 新建（抽屉）→ 生效 / 到期 / 作废（作废二次确认）。
 * 权限：列表 `purchase:view`；其余动作 `purchase:contract`。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, DatePicker, Drawer, Form, Input, InputNumber, Select, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { purchaseContractService } from '@/services/procurement/contract';
import type { CreateContractPayload, PurchaseContractView } from '@/services/procurement/contract';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  ACTIVE: { text: '生效中', color: 'green' },
  EXPIRED: { text: '已到期', color: 'orange' },
  VOID: { text: '已作废', color: 'red' },
};

/** 列表只用到这两个动作的可用性判定；其余状态一律只读。 */
function canActivate(status: string) {
  return status === 'DRAFT';
}
function canVoid(status: string) {
  return status === 'DRAFT' || status === 'ACTIVE';
}

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function ContractListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message, modal } = App.useApp();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const canManage = access.canRead('purchase:contract');

  const run = async (fn: () => Promise<unknown>, okText: string) => {
    try {
      await fn();
      message.success(okText);
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const handleVoid = (row: PurchaseContractView) => {
    modal.confirm({
      title: '作废采购合同',
      content: `确认作废合同 ${row.contractNo}？作废后不可恢复。`,
      okText: '确定',
      cancelText: '取消',
      onOk: () => run(() => purchaseContractService.voidContract(row.id), '合同已作废'),
    });
  };

  const submitCreate = async () => {
    const values = await form.validateFields();
    const payload: CreateContractPayload = {
      supplierId: values.supplierId,
      contractAmount: Number(values.contractAmount),
      currencyCode: values.currencyCode,
      validFrom: values.validFrom,
      validTo: values.validTo,
      terms: values.terms,
    };
    setSaving(true);
    try {
      await purchaseContractService.create(payload);
      message.success('合同已创建');
      setDrawerOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<PurchaseContractView>[] = [
    { title: '合同号', dataIndex: 'contractNo', width: 180, hideInSearch: true },
    {
      title: '供应商 ID',
      dataIndex: 'supplierId',
      width: 110,
      valueType: 'digit',
    },
    {
      title: '合同金额',
      dataIndex: 'contractAmount',
      width: 140,
      hideInSearch: true,
      render: (_, r) => amountText(r.contractAmount),
    },
    { title: '币种', dataIndex: 'currencyCode', width: 80, hideInSearch: true, render: (_, r) => r.currencyCode ?? '—' },
    { title: '生效日', dataIndex: 'validFrom', width: 120, hideInSearch: true, render: (_, r) => r.validFrom ?? '—' },
    { title: '到期日', dataIndex: 'validTo', width: 120, hideInSearch: true, render: (_, r) => r.validTo ?? '—' },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      hideInSearch: true,
      render: (_, r) => statusTag(r.status),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 180,
      render: (_, row) => {
        if (!canManage) return [];
        const actions = [];
        if (canActivate(row.status)) {
          actions.push(
            <Button
              key="activate"
              type="link"
              size="small"
              onClick={() => void run(() => purchaseContractService.activate(row.id), '合同已生效')}
            >
              生效
            </Button>,
          );
        }
        if (row.status === 'ACTIVE') {
          actions.push(
            <Button
              key="expire"
              type="link"
              size="small"
              onClick={() => void run(() => purchaseContractService.expire(row.id), '合同已到期')}
            >
              到期
            </Button>,
          );
        }
        if (canVoid(row.status)) {
          actions.push(
            <Button key="void" type="link" size="small" danger onClick={() => handleVoid(row)}>
              作废
            </Button>,
          );
        }
        return actions;
      },
    },
  ];

  return (
    <>
      <ProTable<PurchaseContractView>
        headerTitle="采购合同列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const supplierId = params.supplierId ? Number(params.supplierId) : undefined;
          const rows = await purchaseContractService.list(supplierId);
          return { data: rows ?? [], total: rows?.length ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() =>
          canManage
            ? [
                <Button key="add" type="primary" onClick={() => setDrawerOpen(true)}>
                  新建合同
                </Button>,
              ]
            : []
        }
      />

      <Drawer
        title="新建采购合同"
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
        <Form form={form} name="procurementContractCreate" layout="vertical" preserve={false} initialValues={{ currencyCode: 'CNY' }}>
          <Form.Item name="supplierId" label="供应商 ID" rules={[{ required: true, message: '请填写供应商 ID' }]}>
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="contractAmount" label="合同金额" rules={[{ required: true, message: '请填写合同金额' }]}>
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
          <Form.Item name="validFrom" label="生效日" rules={[{ required: true, message: '请选择生效日' }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="validTo" label="到期日" rules={[{ required: true, message: '请选择到期日' }]}>
            <DatePicker style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="terms" label="条款">
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Drawer>
    </>
  );
}
