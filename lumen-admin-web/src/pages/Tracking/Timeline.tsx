/**
 * Lumen Admin — 委托单跟踪时间线（Iteration 4.23, T3）.
 *
 * 对应后端 `GET /api/v1/tracking/orders/{orderId}/timeline`（按事件时间升序）。
 * 支持从列表页深链 `?orderId=` 直接进入（事件行的「时间线」按钮）。
 *
 * 里程碑：V49 有 `milestone:view` 权限，但 `MilestoneView` / `TimelineView` 两个 record
 * 在仓库里无任何 controller 暴露（4.23 规格 §5 已登记为遗留），本页只展示事件行上的
 * `mileCode`，不臆造里程碑时间点。
 */

import { Button, Card, Empty, InputNumber, Space, Table, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';

import { trackingService } from '@/services/tracking/tracking';
import type { TrackingEventView } from '@/services/tracking/tracking';

const PIPELINE_LABEL: Record<string, { text: string; color: string }> = {
  RAW: { text: '原始', color: 'default' },
  NORMALIZED: { text: '已清洗', color: 'processing' },
  PUBLISHED: { text: '已发布', color: 'green' },
  DISCARDED: { text: '已丢弃', color: 'red' },
  ANOMALOUS: { text: '异常', color: 'volcano' },
};

const columns: ColumnsType<TrackingEventView> = [
  { title: '事件号', dataIndex: 'eventNo', width: 190 },
  {
    title: '事件时间',
    dataIndex: 'eventTime',
    width: 180,
    render: (v?: string) => v ?? '—',
  },
  {
    title: '规范类型',
    dataIndex: 'eventType',
    width: 130,
    render: (v?: string) => v ?? '—',
  },
  {
    title: '里程碑',
    dataIndex: 'mileCode',
    width: 100,
    render: (v?: string) => v ?? '—',
  },
  {
    title: '状态',
    dataIndex: 'pipelineStatus',
    width: 110,
    render: (v?: string) => {
      const m = PIPELINE_LABEL[v ?? ''] ?? { text: v ?? '—', color: 'default' };
      return <Tag color={m.color}>{m.text}</Tag>;
    },
  },
  {
    title: '描述',
    dataIndex: 'description',
    ellipsis: true,
    render: (v?: string) => v ?? '—',
  },
];

export default function TrackingTimelinePage() {
  const [params, setParams] = useSearchParams();
  const [orderId, setOrderId] = useState<number | undefined>(() => {
    const raw = params.get('orderId');
    const n = raw ? Number(raw) : NaN;
    return Number.isFinite(n) && n > 0 ? n : undefined;
  });
  const [rows, setRows] = useState<TrackingEventView[]>([]);
  const [loading, setLoading] = useState(false);
  const [loaded, setLoaded] = useState(false);

  async function load(id: number) {
    setLoading(true);
    try {
      const data = await trackingService.timeline(id);
      setRows(data ?? []);
      setLoaded(true);
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    // 深链进入时直接加载；未给委托单号则保持空态，不发请求。
    if (orderId === undefined) return;
    void load(orderId);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function onQuery() {
    if (orderId === undefined) return;
    setParams({ orderId: String(orderId) });
    void load(orderId);
  }

  return (
    <Card title="委托单跟踪时间线">
      <Space style={{ marginBottom: 16 }}>
        <span>委托单 ID</span>
        <InputNumber
          aria-label="委托单 ID"
          min={1}
          value={orderId}
          onChange={(v) => setOrderId(v === null ? undefined : v)}
          placeholder="如 11"
        />
        <Button type="primary" onClick={onQuery} disabled={orderId === undefined}>
          查询
        </Button>
      </Space>

      {orderId === undefined ? (
        <Empty description="请输入委托单 ID 后查询跟踪时间线" />
      ) : (
        <Table<TrackingEventView>
          rowKey="id"
          size="small"
          loading={loading}
          columns={columns}
          dataSource={rows}
          pagination={false}
          locale={{
            emptyText: loaded ? (
              <Typography.Text type="secondary">该委托单暂无跟踪事件</Typography.Text>
            ) : (
              '加载中…'
            ),
          }}
        />
      )}
    </Card>
  );
}
