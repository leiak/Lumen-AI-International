/**
 * 4.60 — 客户门户「我的订舱」列表页（只读）.
 *
 * 路由 `/bookings`。后端 `GET /api/customer/bookings` 仅返回当前客户的订舱。
 * 门户端不提供订舱创建/状态动作。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate } from 'react-router-dom';
import {
  BOOKING_CHANNEL_LABEL,
  BOOKING_STATUS_LABEL,
  portalBookingService,
} from '../../services/portalBookingService';
import type { PortalBookingView } from '../../services/portalBookingService';

const columns = (go: (id: number) => void): ColumnsType<PortalBookingView> => [
  { title: '订舱号', dataIndex: 'bookingNo', width: 180, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'bookingStatus',
    width: 110,
    render: (v: string) => <Tag color="blue">{BOOKING_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  {
    title: '渠道',
    dataIndex: 'bookingChannel',
    width: 90,
    render: (v: string) => BOOKING_CHANNEL_LABEL[v] ?? v ?? '—',
  },
  {
    title: '船名/航次',
    key: 'vessel',
    width: 180,
    render: (_, row) => [row.vesselName, row.voyageNo].filter(Boolean).join(' / ') || '—',
  },
  { title: '起运港', dataIndex: 'originPort', width: 100, render: (v) => v ?? '—' },
  { title: '目的港', dataIndex: 'destPort', width: 100, render: (v) => v ?? '—' },
  { title: 'ETD', dataIndex: 'etd', width: 120, render: (v) => v ?? '—' },
  { title: 'ETA', dataIndex: 'eta', width: 120, render: (v) => v ?? '—' },
  {
    title: '操作',
    key: 'action',
    width: 90,
    render: (_, row) => (
      <Button type="link" size="small" onClick={() => go(row.id)}>
        详情
      </Button>
    ),
  },
];

const BookingList: React.FC = () => {
  const navigate = useNavigate();
  const [rows, setRows] = useState<PortalBookingView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError(null);
    portalBookingService
      .list()
      .then((list) => {
        if (alive) setRows(list ?? []);
      })
      .catch((e: { message?: string }) => {
        if (alive) setError(e?.message ?? '加载失败');
      })
      .finally(() => {
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
  }, []);

  return (
    <div>
      {error && <Alert type="error" message={error} showIcon style={{ marginBottom: 16 }} />}
      <Spin spinning={loading}>
        <Card title="我的订舱">
          <Table<PortalBookingView>
            rowKey="id"
            size="small"
            pagination={false}
            columns={columns((id) => navigate(`/bookings/${id}`))}
            dataSource={rows}
            locale={{ emptyText: '暂无订舱' }}
          />
        </Card>
      </Spin>
    </div>
  );
};

export default BookingList;
