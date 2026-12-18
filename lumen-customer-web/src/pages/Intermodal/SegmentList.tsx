/**
 * 4.25-T2 — 客户侧运输段列表（只读）.
 *
 * 入口：`/segments?orderId=`。后端 CustomerSegmentController 只有两个 GET，
 * customerId 从 JWT 取并做归属校验；页面不提供任何建单/推进/交接动作。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Empty, InputNumber, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate, useSearchParams } from 'react-router-dom';

import {
  OVERALL_STATUS_LABEL,
  SEGMENT_MODE_LABEL,
  SEGMENT_STATUS_LABEL,
  portalSegmentService,
} from '../../services/portalSegmentService';
import type { PortalOverallView, PortalSegmentView } from '../../services/portalSegmentService';

const buildColumns = (nav: (path: string) => void): ColumnsType<PortalSegmentView> => [
  { title: '段号', dataIndex: 'segmentNoLabel', width: 180, render: (v) => v ?? '—' },
  {
    title: '运输模式',
    dataIndex: 'segmentMode',
    width: 110,
    render: (v: string) => SEGMENT_MODE_LABEL[v] ?? v ?? '—',
  },
  { title: '起点 ID', dataIndex: 'originId', width: 100, render: (v) => v ?? '—' },
  { title: '终点 ID', dataIndex: 'destId', width: 100, render: (v) => v ?? '—' },
  { title: '承运人 ID', dataIndex: 'carrierId', width: 110, render: (v) => v ?? '—' },
  { title: 'ETD', dataIndex: 'etd', width: 120, render: (v) => v ?? '—' },
  { title: 'ETA', dataIndex: 'eta', width: 120, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'segmentStatus',
    width: 110,
    render: (v: string) => <Tag color="blue">{SEGMENT_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  {
    title: '操作',
    key: 'action',
    width: 90,
    render: (_, row) => (
      <Button type="link" size="small" onClick={() => nav(`/segments/${row.id}`)}>
        详情
      </Button>
    ),
  },
];

const SegmentList: React.FC = () => {
  const nav = useNavigate();
  const columns = buildColumns(nav);
  const [params, setParams] = useSearchParams();
  const queryOrderId = params.get('orderId');
  const [input, setInput] = useState<string>(queryOrderId ?? '');
  const [rows, setRows] = useState<PortalSegmentView[]>([]);
  const [overall, setOverall] = useState<PortalOverallView | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const n = queryOrderId ? Number(queryOrderId) : NaN;
    if (!Number.isFinite(n) || n <= 0) {
      setRows([]);
      setOverall(null);
      setError(null);
      return;
    }
    setInput(String(n));
    let active = true;
    setLoading(true);
    setError(null);
    Promise.all([portalSegmentService.byOrder(n), portalSegmentService.overall(n)])
      .then(([list, merged]) => {
        if (!active) return;
        setRows(list ?? []);
        setOverall(merged ?? null);
      })
      .catch((e: { message?: string }) => {
        if (active) setError(e.message ?? '加载失败');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [queryOrderId]);

  const query = () => {
    const value = input.trim();
    if (value) setParams({ orderId: value });
  };

  return (
    <div>
      <Card title="我的运输段" style={{ marginBottom: 16 }}>
        <Space wrap>
          <InputNumber
            min={1}
            placeholder="委托单 ID"
            value={input ? Number(input) : null}
            onChange={(v) => setInput(v === null ? '' : String(v))}
          />
          <Button type="primary" onClick={query}>
            查询
          </Button>
        </Space>
      </Card>

      {error && <Alert type="error" message={error} showIcon style={{ marginBottom: 16 }} />}

      {overall && (
        <Descriptions title="联运整体状态" bordered column={4} size="small" style={{ marginBottom: 16 }}>
          <Descriptions.Item label="状态">
            <Tag color="blue">
              {OVERALL_STATUS_LABEL[overall.overallStatus ?? ''] ?? overall.overallStatus ?? '—'}
            </Tag>
          </Descriptions.Item>
          <Descriptions.Item label="总段数">{overall.totalSegments ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="已送达">{overall.deliveredSegments ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="异常段">{overall.exceptionSegments ?? '—'}</Descriptions.Item>
        </Descriptions>
      )}

      <Spin spinning={loading}>
        {queryOrderId ? (
          <Table<PortalSegmentView>
            rowKey="id"
            columns={columns}
            dataSource={rows}
            pagination={false}
            size="small"
            locale={{ emptyText: '暂无运输段' }}
          />
        ) : (
          <Empty description="请先输入委托单号后查询" />
        )}
      </Spin>
    </div>
  );
};

export default SegmentList;
