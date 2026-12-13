/**
 * Lumen Admin — 订舱列表（Iteration 4.22, T5）.
 *
 * 对应后端 `/api/v1/bookings`（`BookingController`）。`GET /bookings` 是本迭代
 * 给后端补的列表端点（此前只有 get 与 8 个动作方法）。
 *
 * 订舱由委托单驱动（需要 orderId + 箱货明细 + 各截关时间），列表页**不放开新建**；
 * 建单入口留待与委托单详情联动时再做。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { Button, Tag } from 'antd';
import { useRef } from 'react';
import { useNavigate } from 'react-router-dom';

import { bookingService } from '@/services/booking/booking';
import type { BookingView } from '@/services/booking/booking';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待提交', color: 'default' },
  APPLYING: { text: '订舱中', color: 'processing' },
  BOOKED: { text: '已接单', color: 'blue' },
  CONFIRMED: { text: '舱位确认', color: 'cyan' },
  ALLOCATED: { text: '已放舱', color: 'geekblue' },
  CUTOFF_PASSED: { text: '已过截关', color: 'orange' },
  LOADED: { text: '已装船', color: 'green' },
  IN_TRANSIT: { text: '在途', color: 'green' },
  RETURNED: { text: '已退舱', color: 'red' },
  AMENDED: { text: '已变更', color: 'gold' },
  CANCELLED: { text: '已取消', color: 'red' },
  COMPLETED: { text: '已完成', color: 'default' },
};

function statusTag(status: string) {
  const m = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

function vesselText(row: BookingView) {
  const v = row.vesselName ?? '—';
  const n = row.voyageNo ?? '—';
  return `${v} / ${n}`;
}

function portText(row: BookingView) {
  return `${row.originPort ?? '—'} → ${row.destPort ?? '—'}`;
}

export default function BookingListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();

  const columns: ProColumns<BookingView>[] = [
    { title: '订舱号', dataIndex: 'bookingNo', width: 180, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 120, valueType: 'digit' },
    { title: '船名 / 航次', dataIndex: 'vesselName', width: 200, hideInSearch: true, render: (_, r) => vesselText(r) },
    { title: '航线', dataIndex: 'originPort', width: 150, hideInSearch: true, render: (_, r) => portText(r) },
    { title: 'ETD', dataIndex: 'etd', width: 120, hideInSearch: true, render: (_, r) => r.etd ?? '—' },
    {
      title: '截关时间',
      dataIndex: 'cutOffAt',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.cutOffAt ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'bookingStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => statusTag(r.bookingStatus),
    },
    { title: '渠道', dataIndex: 'bookingChannel', width: 100, hideInSearch: true, render: (_, r) => r.bookingChannel ?? '—' },
    {
      title: '确认号',
      dataIndex: 'bookingConfirmNo',
      width: 140,
      hideInSearch: true,
      render: (_, r) => r.bookingConfirmNo ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 90,
      render: (_, row) => [
        <Button key="detail" type="link" size="small" onClick={() => nav(`/booking/bookings/${row.id}`)}>
          详情
        </Button>,
      ],
    },
  ];

  return (
    <ProTable<BookingView>
      headerTitle="订舱列表"
      actionRef={actionRef as never}
      rowKey="id"
      columns={columns}
      search={{ labelWidth: 'auto' }}
      request={async (params) => {
        // 列的 dataIndex 是 bookingStatus，后端 query 参数叫 status。
        const rows = await bookingService.list(
          params.bookingStatus as string | undefined,
          params.orderId ? Number(params.orderId) : undefined,
        );
        return { data: rows ?? [], total: rows?.length ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      toolBarRender={() => []}
    />
  );
}
