/**
 * 4.25-T4 — 客户侧退货申请列表（只读）.
 *
 * 后端 CustomerReverseController 的 myRequests 按 JWT 里的 customerId 取数，
 * 页面无需 orderId；「详情」跳 /returns/{id}。客户侧无写端点。
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate } from 'react-router-dom';

import {
  REQUEST_STATUS_LABEL,
  RETURN_TYPE_LABEL,
  portalReverseService,
} from '../../services/portalReverseService';
import type { PortalReturnRequest } from '../../services/portalReverseService';

const RequestList: React.FC = () => {
  const nav = useNavigate();
  const [rows, setRows] = useState<PortalReturnRequest[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    portalReverseService
      .myRequests()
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
  }, []);

  const columns: ColumnsType<PortalReturnRequest> = [
    { title: '退货单号', dataIndex: 'returnNo', width: 180, render: (v) => v ?? '—' },
    {
      title: '退货类型',
      dataIndex: 'returnType',
      width: 120,
      render: (v: string) => RETURN_TYPE_LABEL[v] ?? v ?? '—',
    },
    { title: '关联委托单', dataIndex: 'orderId', width: 120, render: (v) => v ?? '—' },
    { title: '退货数量', dataIndex: 'returnQty', width: 110, align: 'right' },
    {
      title: '状态',
      dataIndex: 'requestStatus',
      width: 110,
      render: (v: string) => <Tag color="blue">{REQUEST_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
    },
    { title: '审批时间', dataIndex: 'decisionAt', width: 180, render: (v) => v ?? '—' },
    {
      title: '操作',
      width: 90,
      render: (_, row) => (
        <Button type="link" onClick={() => nav(`/returns/${row.id}`)}>
          详情
        </Button>
      ),
    },
  ];

  return (
    <Card title="我的退货单">
      {error && <Alert type="error" message={error} showIcon style={{ marginBottom: 16 }} />}
      <Spin spinning={loading}>
        <Table<PortalReturnRequest>
          rowKey="id"
          columns={columns}
          dataSource={rows}
          pagination={false}
          size="small"
          locale={{ emptyText: '暂无退货单' }}
        />
      </Spin>
    </Card>
  );
};

export default RequestList;
