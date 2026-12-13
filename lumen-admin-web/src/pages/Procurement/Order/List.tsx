/**
 * Lumen Admin — 采购订单列表（Iteration 4.21, T5）.
 *
 * 对应后端 `/api/v1/procurement/orders`；状态机 PURCHASE_ORDER（9 态）。
 * 订单**只能由采购申请转单产生**，所以这里不给「新建」入口，
 * 只做「按供应商/状态过滤 → 进详情做提交/确认/收货/取消/关单」。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { Button, Tag } from 'antd';
import { useRef } from 'react';
import { useNavigate } from 'react-router-dom';

import { purchaseOrderService } from '@/services/procurement/order';
import type { PurchaseOrderView } from '@/services/procurement/order';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  SUBMITTED: { text: '已提交', color: 'blue' },
  CONFIRMED: { text: '已确认', color: 'cyan' },
  PARTIAL_RECEIVED: { text: '部分到货', color: 'orange' },
  RECEIVED: { text: '已到货', color: 'green' },
  CLOSED: { text: '已关单', color: 'default' },
  CANCELLED: { text: '已取消', color: 'red' },
};

function amountText(value: number | string | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function OrderListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();

  const columns: ProColumns<PurchaseOrderView>[] = [
    { title: '订单号', dataIndex: 'poNo', width: 180, hideInSearch: true },
    { title: '来源申请', dataIndex: 'prId', width: 110, hideInSearch: true, render: (_, r) => r.prId ?? '—' },
    {
      title: '供应商 ID',
      dataIndex: 'supplierId',
      width: 120,
      valueType: 'digit',
    },
    {
      title: '订单金额',
      dataIndex: 'orderAmount',
      width: 130,
      hideInSearch: true,
      render: (_, r) => amountText(r.orderAmount),
    },
    {
      title: '状态',
      dataIndex: 'poStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.poStatus),
    },
    { title: '预计到货', dataIndex: 'eta', width: 120, hideInSearch: true, render: (_, r) => r.eta ?? '—' },
    {
      title: '到货时间',
      dataIndex: 'receivedAt',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.receivedAt ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 90,
      render: (_, row) => [
        <Button key="detail" type="link" size="small" onClick={() => nav(`/procurement/orders/${row.id}`)}>
          详情
        </Button>,
      ],
    },
  ];

  return (
    <ProTable<PurchaseOrderView>
      headerTitle="采购订单列表"
      actionRef={actionRef as never}
      rowKey="id"
      columns={columns}
      search={{ labelWidth: 'auto' }}
      request={async (params) => {
        // 列的 dataIndex 是 poStatus，后端 query 参数叫 status —— 这里改名。
        const rows = await purchaseOrderService.list({
          supplierId: params.supplierId ? Number(params.supplierId) : undefined,
          status: params.poStatus as string | undefined,
        });
        return { data: rows ?? [], total: rows?.length ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      toolBarRender={() => []}
    />
  );
}
