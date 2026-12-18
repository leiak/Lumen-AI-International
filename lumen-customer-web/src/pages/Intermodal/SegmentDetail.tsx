/**
 * 4.40 — 客户侧运输段详情（只读）.
 *
 * 入口：`/segments/:id`，由列表行「详情」进入。后端 `GET /customer/segments/{id}`
 * 在 service 层按委托单校验客户归属，跨客户 403；页面不提供任何写操作。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Descriptions, Result, Spin, Tag } from 'antd';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';

import {
  SEGMENT_MODE_LABEL,
  SEGMENT_STATUS_LABEL,
  portalSegmentService,
} from '../../services/portalSegmentService';
import type { PortalSegmentView } from '../../services/portalSegmentService';

const SegmentDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const segmentId = Number(id);
  const nav = useNavigate();
  const [detail, setDetail] = useState<PortalSegmentView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!Number.isInteger(segmentId) || segmentId <= 0) {
      setError('无效的段 ID');
      setLoading(false);
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    portalSegmentService
      .detail(segmentId)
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
  }, [segmentId]);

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
    return <Alert type="warning" message="无效的段 ID" showIcon />;
  }

  return (
    <div>
      <Button icon={<ArrowLeftOutlined />} onClick={() => nav('/segments')} style={{ marginBottom: 16 }}>
        返回列表
      </Button>

      <Descriptions title="运输段详情" bordered column={3} size="small">
        <Descriptions.Item label="段号">{detail.segmentNoLabel ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="段序">{detail.segmentNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color="blue">
            {SEGMENT_STATUS_LABEL[detail.segmentStatus] ?? detail.segmentStatus ?? '—'}
          </Tag>
        </Descriptions.Item>
        <Descriptions.Item label="运输模式">
          {SEGMENT_MODE_LABEL[detail.segmentMode ?? ''] ?? detail.segmentMode ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{detail.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="承运人 ID">{detail.carrierId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="起点 ID">{detail.originId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="终点 ID">{detail.destId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="交接事件 ID">{detail.handoverEventId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETD">{detail.etd ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETA">{detail.eta ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="请求号">{detail.requestId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注" span={3}>
          {detail.remark ?? '—'}
        </Descriptions.Item>
      </Descriptions>
    </div>
  );
};

export default SegmentDetail;
