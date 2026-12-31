/**
 * Lumen Admin — 订舱列表（Iteration 4.22, T5）.
 *
 * 对应后端 `/api/v1/bookings`（`BookingController`）。`GET /bookings` 是本迭代
 * 给后端补的列表端点（此前只有 get 与 8 个动作方法）。
 *
 * 4.58 起工具栏开放「新建订舱」入口（`booking:create`）→ `/booking/bookings/new`；
 * 委托单详情页也有「创建订舱」入口（带 `?orderId=` 预选并带入）。建单页见 `Booking/Form.tsx`。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Tag } from 'antd';
import { useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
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
  const access = useAccess();
  const { message } = App.useApp();
  // 导出用「当前筛选」——ProTable 的 query 只在 request 回调里给，这里存一份给工具栏按钮用。
  const [currentQuery, setCurrentQuery] = useState<{ status?: string; orderId?: number }>({});
  const [exporting, setExporting] = useState<'xlsx' | 'pdf' | null>(null);

  /** 按当前筛选导出并把 blob 触发为浏览器下载（4.31）。 */
  const doExport = async (format: 'xlsx' | 'pdf') => {
    setExporting(format);
    try {
      const blob = await bookingService.export(format, { ...currentQuery });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `订舱单.${format}`;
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
        const query = {
          status: params.bookingStatus as string | undefined,
          orderId: params.orderId ? Number(params.orderId) : undefined,
        };
        setCurrentQuery(query);
        const rows = await bookingService.list(query.status, query.orderId);
        return { data: rows ?? [], total: rows?.length ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      toolBarRender={() => {
        const tools: ReactNode[] = [];
        if (access.canRead('booking:create') && access.canRead('booking:view')) {
          tools.push(
            <Button
              key="create"
              type="primary"
              onClick={() => nav('/booking/bookings/new')}
            >
              新建订舱
            </Button>,
          );
        }
        if (access.canRead('booking:view')) {
          tools.push(
            <Button key="export-xlsx" loading={exporting === 'xlsx'} onClick={() => void doExport('xlsx')}>
              导出 Excel
            </Button>,
            <Button key="export-pdf" loading={exporting === 'pdf'} onClick={() => void doExport('pdf')}>
              导出 PDF
            </Button>,
          );
        }
        return tools;
      }}
    />
  );
}
