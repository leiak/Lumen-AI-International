/**
 * Lumen Admin — 跟踪事件列表（Iteration 4.23, T3）.
 *
 * 对应后端 `GET /api/v1/tracking/events`（4.23-T1 补的列表端点）。
 * 事件入站由承运人网关驱动（`tracking:ingest`），本页**只读**，工具栏不放开新建。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { Tag, Typography } from 'antd';
import { useRef } from 'react';
import { useNavigate } from 'react-router-dom';

import { trackingService } from '@/services/tracking/tracking';
import type { TrackingEventView } from '@/services/tracking/tracking';

const PIPELINE_LABEL: Record<string, { text: string; color: string }> = {
  RAW: { text: '原始', color: 'default' },
  NORMALIZED: { text: '已清洗', color: 'processing' },
  PUBLISHED: { text: '已发布', color: 'green' },
  DISCARDED: { text: '已丢弃', color: 'red' },
  ANOMALOUS: { text: '异常', color: 'volcano' },
};

const DISCARD_REASON_LABEL: Record<string, string> = {
  UNRECOGNIZED_TYPE: '类型未识别',
  DUPLICATE_WITHIN_TOLERANCE: '容差内重复',
};

function pipelineTag(status?: string) {
  const m = PIPELINE_LABEL[status ?? ''] ?? { text: status ?? '—', color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function TrackingListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const nav = useNavigate();

  const columns: ProColumns<TrackingEventView>[] = [
    { title: '事件号', dataIndex: 'eventNo', width: 190, hideInSearch: true },
    { title: '委托单 ID', dataIndex: 'orderId', width: 120, valueType: 'digit' },
    {
      title: '原始类型 → 规范类型',
      dataIndex: 'rawType',
      width: 200,
      hideInSearch: true,
      render: (_, r) => `${r.rawType ?? '—'} → ${r.eventType ?? '—'}`,
    },
    {
      title: '事件时间',
      dataIndex: 'eventTime',
      width: 170,
      hideInSearch: true,
      render: (_, r) => r.eventTime ?? '—',
    },
    {
      title: '管道状态',
      dataIndex: 'pipelineStatus',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(PIPELINE_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, r) => pipelineTag(r.pipelineStatus),
    },
    {
      title: '里程碑',
      dataIndex: 'mileCode',
      width: 100,
      hideInSearch: true,
      render: (_, r) => r.mileCode ?? '—',
    },
    {
      title: '描述',
      dataIndex: 'description',
      ellipsis: true,
      hideInSearch: true,
      render: (_, r) => r.description ?? '—',
    },
    {
      title: '丢弃原因',
      dataIndex: 'discardedReason',
      width: 130,
      hideInSearch: true,
      render: (_, r) =>
        r.discardedReason ? (
          <Typography.Text type="danger">
            {DISCARD_REASON_LABEL[r.discardedReason] ?? r.discardedReason}
          </Typography.Text>
        ) : (
          '—'
        ),
    },
    {
      title: '操作',
      valueType: 'option',
      width: 100,
      render: (_, row) =>
        row.orderId ? [
          <Typography.Link
            key="timeline"
            onClick={() => nav(`/tracking/timeline?orderId=${row.orderId}`)}
          >
            时间线
          </Typography.Link>,
        ] : [],
    },
  ];

  return (
    <ProTable<TrackingEventView>
      headerTitle="跟踪事件"
      actionRef={actionRef as never}
      rowKey="id"
      columns={columns}
      search={{ labelWidth: 'auto' }}
      request={async (params) => {
        // 列 dataIndex 是 pipelineStatus，后端 query 参数同名。
        const rows = await trackingService.listEvents({
          orderId: params.orderId ? Number(params.orderId) : undefined,
          pipelineStatus: params.pipelineStatus as string | undefined,
        });
        return { data: rows ?? [], total: rows?.length ?? 0, success: true };
      }}
      pagination={{ defaultPageSize: 20, showSizeChanger: true }}
      toolBarRender={() => []}
    />
  );
}
