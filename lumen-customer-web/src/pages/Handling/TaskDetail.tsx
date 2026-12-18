/**
 * 4.40 — 客户侧转运任务详情（只读）.
 *
 * 入口：`/handling/:id`，由列表行「详情」进入。后端 `GET /customer/handling/tasks/{id}`
 * 在 service 层按委托单校验客户归属，跨客户 403；页面不提供任何写操作。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Descriptions, Result, Spin, Tag } from 'antd';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';

import {
  TS_MODE_LABEL,
  TS_STATUS_LABEL,
  portalHandlingService,
} from '../../services/portalHandlingService';
import type { PortalTaskView } from '../../services/portalHandlingService';

const TaskDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const taskId = Number(id);
  const nav = useNavigate();
  const [detail, setDetail] = useState<PortalTaskView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!Number.isInteger(taskId) || taskId <= 0) {
      setError('无效的任务 ID');
      setLoading(false);
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    portalHandlingService
      .task(taskId)
      .then((row) => {
        if (active) setDetail(row);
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
  }, [taskId]);

  if (loading && !detail) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  if (error) {
    return error.startsWith('无效') ? (
      <Alert type="warning" message={error} showIcon />
    ) : (
      <Result status="error" title="加载失败" subTitle={error} />
    );
  }

  if (!detail) {
    return <Alert type="warning" message="无效的任务 ID" showIcon />;
  }

  return (
    <div>
      <Button icon={<ArrowLeftOutlined />} onClick={() => nav('/handling')} style={{ marginBottom: 16 }}>
        返回列表
      </Button>

      <Descriptions title="转运任务详情" bordered column={3} size="small">
        <Descriptions.Item label="任务号">{detail.taskNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{detail.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color="blue">{TS_STATUS_LABEL[detail.tsStatus] ?? detail.tsStatus ?? '—'}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="转运方式">
          {TS_MODE_LABEL[detail.tsMode ?? ''] ?? detail.tsMode ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="起始段 ID">{detail.fromSegmentId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="目标段 ID">{detail.toSegmentId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="中转枢纽 ID">{detail.transitHubId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="装卸资源 ID">{detail.resourceId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="请求号">{detail.requestId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="计划时间">{detail.plannedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="实际时间">{detail.actualAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注" span={3}>
          {detail.remark ?? '—'}
        </Descriptions.Item>
      </Descriptions>
    </div>
  );
};

export default TaskDetail;
