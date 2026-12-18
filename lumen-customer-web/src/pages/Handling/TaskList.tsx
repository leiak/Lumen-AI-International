/**
 * 4.25-T3 — 客户侧转运任务列表（只读）.
 *
 * 入口：`/handling?orderId=`。后端 CustomerHandlingController 只有
 * `GET /orders/{orderId}`；客户侧无工单接口、无动作端点。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Empty, InputNumber, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate, useSearchParams } from 'react-router-dom';

import {
  TS_MODE_LABEL,
  TS_STATUS_LABEL,
  portalHandlingService,
} from '../../services/portalHandlingService';
import type { PortalTaskView } from '../../services/portalHandlingService';

const buildColumns = (nav: (path: string) => void): ColumnsType<PortalTaskView> => [
  { title: '任务号', dataIndex: 'taskNo', width: 180, render: (v) => v ?? '—' },
  {
    title: '转运方式',
    dataIndex: 'tsMode',
    width: 110,
    render: (v: string) => TS_MODE_LABEL[v] ?? v ?? '—',
  },
  { title: '中转枢纽 ID', dataIndex: 'transitHubId', width: 120, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'tsStatus',
    width: 110,
    render: (v: string) => <Tag color="blue">{TS_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  { title: '计划时间', dataIndex: 'plannedAt', width: 180, render: (v) => v ?? '—' },
  { title: '实际时间', dataIndex: 'actualAt', width: 180, render: (v) => v ?? '—' },
  {
    title: '操作',
    key: 'action',
    width: 90,
    render: (_, row) => (
      <Button type="link" size="small" onClick={() => nav(`/handling/${row.id}`)}>
        详情
      </Button>
    ),
  },
];

const TaskList: React.FC = () => {
  const nav = useNavigate();
  const columns = buildColumns(nav);
  const [params, setParams] = useSearchParams();
  const queryOrderId = params.get('orderId');
  const [input, setInput] = useState<string>(queryOrderId ?? '');
  const [rows, setRows] = useState<PortalTaskView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const n = queryOrderId ? Number(queryOrderId) : NaN;
    if (!Number.isFinite(n) || n <= 0) {
      setRows([]);
      setError(null);
      return;
    }
    setInput(String(n));
    let active = true;
    setLoading(true);
    setError(null);
    portalHandlingService
      .byOrder(n)
      .then((list) => {
        if (active) setRows(list ?? []);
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
      <Card title="我的转运任务" style={{ marginBottom: 16 }}>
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

      <Spin spinning={loading}>
        {queryOrderId ? (
          <Table<PortalTaskView>
            rowKey="id"
            columns={columns}
            dataSource={rows}
            pagination={false}
            size="small"
            locale={{ emptyText: '暂无转运任务' }}
          />
        ) : (
          <Empty description="请先输入委托单号后查询" />
        )}
      </Spin>
    </div>
  );
};

export default TaskList;
