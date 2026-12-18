/**
 * 4.25-T4 — 客户侧退货申请详情（只读）.
 *
 * myRequest + myOrder + myInspections（4.40）三个只读 GET；customerId 从 JWT 取，后端校验归属。
 * 质检记录按逆向单 ID 取（与 myOrder 同一条申请归属校验链路），取失败不影响主详情。
 * 客户侧没有任何状态动作按钮。
 */

import React, { useEffect, useState } from 'react';
import {
  Button,
  Descriptions,
  Empty,
  Result,
  Spin,
  Table,
  Tag,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { ArrowLeftOutlined } from '@ant-design/icons';
import { useNavigate, useParams } from 'react-router-dom';

import {
  RETURN_ORDER_STATUS_LABEL,
  REQUEST_STATUS_LABEL,
  RETURN_TYPE_LABEL,
  portalReverseService,
} from '../../services/portalReverseService';
import type {
  PortalInspection,
  PortalReturnItem,
  PortalReturnOrder,
  PortalReturnRequest,
} from '../../services/portalReverseService';

const inspectionColumns: ColumnsType<PortalInspection> = [
  { title: '记录 ID', dataIndex: 'id', width: 100 },
  { title: '质检人 ID', dataIndex: 'inspectedBy', width: 110, render: (v) => v ?? '—' },
  { title: '结果', dataIndex: 'result', width: 110, render: (v) => v ?? '—' },
  { title: '处置', dataIndex: 'disposition', width: 140, render: (v) => v ?? '—' },
  { title: '备注', dataIndex: 'remark', render: (v) => v ?? '—' },
];

const itemColumns: ColumnsType<PortalReturnItem> = [
  { title: 'SKU', dataIndex: 'sku', width: 160, render: (v) => v ?? '—' },
  { title: '数量', dataIndex: 'qty', width: 90, align: 'right' },
  { title: '批次', dataIndex: 'batchNo', width: 130, render: (v) => v ?? '—' },
  { title: '处置', dataIndex: 'disposition', width: 130, render: (v) => v ?? '—' },
  { title: '已处理数量', dataIndex: 'processedQty', width: 120, align: 'right' },
];

const RequestDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const requestId = Number(id);
  const nav = useNavigate();
  const [request, setRequest] = useState<PortalReturnRequest | null>(null);
  const [order, setOrder] = useState<PortalReturnOrder | null>(null);
  const [inspections, setInspections] = useState<PortalInspection[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!Number.isFinite(requestId)) {
      setError('无效的退货单 ID');
      setLoading(false);
      return;
    }
    let active = true;
    setLoading(true);
    setError(null);
    Promise.all([portalReverseService.myRequest(requestId), portalReverseService.myOrder(requestId)])
      .then(([req, ord]) => {
        if (!active) return;
        setRequest(req);
        setOrder(ord);
        // 4.40 质检记录：按逆向单 ID 取，归属由后端按 requestRef 校验；
        // 取数失败只显示空态，不覆盖主详情的 error。
        if (ord?.id) {
          portalReverseService
            .myInspections(ord.id)
            .then((list) => {
              if (active) setInspections(list ?? []);
            })
            .catch(() => {
              if (active) setInspections([]);
            });
        }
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
  }, [requestId]);

  if (loading && !request) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  if (error) {
    return <Result status="error" title="加载失败" subTitle={error} />;
  }

  if (!request) {
    return <Empty description="未找到退货单" />;
  }

  const orderColumns: ColumnsType<PortalReturnOrder> = [
    { title: '逆向单号', dataIndex: 'returnOrderNo', width: 180 },
    {
      title: '状态',
      dataIndex: 'returnOrderStatus',
      width: 110,
      render: (v: string) => (
        <Tag color="blue">{RETURN_ORDER_STATUS_LABEL[v] ?? v ?? '—'}</Tag>
      ),
    },
    { title: '退货运费', dataIndex: 'returnFreight', width: 110, align: 'right' },
    { title: '退费金额', dataIndex: 'refundAmount', width: 110, align: 'right' },
  ];

  return (
    <div>
      <Button icon={<ArrowLeftOutlined />} onClick={() => nav('/returns')} style={{ marginBottom: 16 }}>
        返回列表
      </Button>

      <Descriptions title="退货申请" bordered column={3} size="small">
        <Descriptions.Item label="退货单号">{request.returnNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color="blue">{REQUEST_STATUS_LABEL[request.requestStatus] ?? request.requestStatus}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="退货类型">
          {RETURN_TYPE_LABEL[request.returnType ?? ''] ?? request.returnType ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="关联委托单">{request.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="退货数量">{request.returnQty ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="审批人 ID">{request.approverId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="审批时间">{request.decisionAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="退货原因" span={2}>
          {request.reason ?? '—'}
        </Descriptions.Item>
      </Descriptions>

      {order ? (
        <>
          <Table<PortalReturnOrder>
            style={{ marginTop: 16 }}
            rowKey="id"
            title={() => '逆向单'}
            columns={orderColumns}
            dataSource={[order]}
            pagination={false}
            size="small"
          />
          <Table<PortalReturnItem>
            style={{ marginTop: 16 }}
            rowKey={(r) => String(r.id ?? r.sku)}
            title={() => '收货明细'}
            columns={itemColumns}
            dataSource={order.items ?? []}
            pagination={false}
            size="small"
            locale={{ emptyText: '暂无明细' }}
          />
          <Table<PortalInspection>
            style={{ marginTop: 16 }}
            rowKey="id"
            title={() => '质检记录'}
            columns={inspectionColumns}
            dataSource={inspections}
            pagination={false}
            size="small"
            locale={{ emptyText: '暂无质检记录' }}
          />
        </>
      ) : (
        <Empty description="尚未生成逆向单" style={{ marginTop: 16 }} />
      )}
    </div>
  );
};

export default RequestDetail;
