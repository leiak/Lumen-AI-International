/**
 * Lumen Admin — 成本归集列表（Iteration 4.56）.
 *
 * 对应后端 `/api/v1/profit/cost-items`（GET 分页 / POST 录入）：
 * 成本行按委托单归集，segmentId 为空表示订单级公共成本（参与分摊）；
 * 原币金额按汇率折算为本币金额（baseAmount = amount × exchangeRate）。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Form, Input, InputNumber, Modal, Select, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { PROFIT_PERMS, profitService } from '@/services/profit/profit';
import type { CostItemVO, CreateCostItemRequest } from '@/services/profit/profit';

export const COST_TYPE_LABEL: Record<string, string> = {
  FREIGHT: '运费',
  PORT: '港杂费',
  TRUCKING: '拖车费',
  CUSTOMS: '报关费',
  HANDLING: '操作费',
  WAREHOUSE: '仓储费',
  OTHER: '其他',
};

const COST_TYPE_OPTIONS = Object.entries(COST_TYPE_LABEL).map(([value, label]) => ({
  value,
  label,
}));

interface CostFormValues {
  orderId: number;
  segmentId?: number | null;
  costType: string;
  amount: number;
  currencyCode?: string;
  exchangeRate?: number;
  remark?: string;
}

export default function ProfitCostItemsPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm<CostFormValues>();

  const submitCreate = async () => {
    const values = await form.validateFields();
    const payload: CreateCostItemRequest = {
      orderId: Number(values.orderId),
      costType: values.costType,
      amount: Number(values.amount),
    };
    if (values.segmentId != null) {
      payload.segmentId = Number(values.segmentId);
    }
    const currency = values.currencyCode?.trim();
    if (currency) {
      payload.currencyCode = currency.toUpperCase();
    }
    if (values.exchangeRate != null) {
      payload.exchangeRate = Number(values.exchangeRate);
    }
    const remark = values.remark?.trim();
    if (remark) {
      payload.remark = remark;
    }
    setSaving(true);
    try {
      await profitService.createCostItem(payload);
      message.success('成本行已录入');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<CostItemVO>[] = [
    { title: '成本单号', dataIndex: 'costNo', width: 190 },
    {
      title: '委托单ID',
      dataIndex: 'orderId',
      width: 110,
      valueType: 'digit',
    },
    {
      title: '关联段',
      dataIndex: 'segmentId',
      width: 100,
      hideInSearch: true,
      render: (_, row) => (row.segmentId == null ? '公共池' : row.segmentId),
    },
    {
      title: '成本类型',
      dataIndex: 'costType',
      width: 110,
      valueType: 'select',
      fieldProps: { options: COST_TYPE_OPTIONS },
      render: (_, row) => (
        <Tag>{COST_TYPE_LABEL[row.costType] ?? row.costType}</Tag>
      ),
    },
    {
      title: '原币金额',
      dataIndex: 'amount',
      width: 150,
      hideInSearch: true,
      render: (_, row) => `${row.amount} ${row.currencyCode}`,
    },
    {
      title: '汇率',
      dataIndex: 'exchangeRate',
      width: 100,
      hideInSearch: true,
    },
    {
      title: '本币金额',
      dataIndex: 'baseAmount',
      width: 120,
      hideInSearch: true,
    },
    { title: '备注', dataIndex: 'remark', width: 180, hideInSearch: true, ellipsis: true },
    {
      title: '录入时间',
      dataIndex: 'createdAt',
      width: 180,
      hideInSearch: true,
      ellipsis: true,
    },
  ];

  return (
    <>
      <ProTable<CostItemVO>
        headerTitle="成本归集列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await profitService.listCostItems({
            pageNum: params.current,
            pageSize: params.pageSize,
            orderId: params.orderId ? Number(params.orderId) : undefined,
            costType: (params.costType as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools = [];
          if (access.canRead(PROFIT_PERMS.costCreate)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建成本项
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Modal
        title="新建成本项"
        open={createOpen}
        onOk={() => void submitCreate()}
        okText="保存"
        confirmLoading={saving}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form
          form={form}
          name="profitCostCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ costType: 'FREIGHT', currencyCode: 'CNY', exchangeRate: 1 }}
        >
          <Form.Item
            name="orderId"
            label="委托单ID"
            rules={[{ required: true, message: '请填写委托单ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} placeholder="t_order.id" />
          </Form.Item>
          <Form.Item
            name="segmentId"
            label="关联段ID"
            tooltip="留空表示订单级公共成本，参与分摊"
          >
            <InputNumber min={1} style={{ width: '100%' }} placeholder="留空=公共池" />
          </Form.Item>
          <Form.Item
            name="costType"
            label="成本类型"
            rules={[{ required: true, message: '请选择成本类型' }]}
          >
            <Select options={COST_TYPE_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="amount"
            label="金额"
            rules={[{ required: true, message: '请填写金额' }]}
          >
            <InputNumber min={0.0001} step={0.01} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="currencyCode" label="币种">
            <Input maxLength={3} placeholder="CNY" />
          </Form.Item>
          <Form.Item name="exchangeRate" label="汇率">
            <InputNumber min={0.000001} step={0.01} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
