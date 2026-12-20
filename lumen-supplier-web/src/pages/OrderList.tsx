import { useEffect, useState } from 'react';
import { Alert, Card, Table, Tag } from 'antd';
import { supplierPortalService } from '../services/supplierService';
import type { OrderView } from '../types/supplier';

/** 4.48 供应商采购订单只读列表（无写操作）. */
export default function OrderList() {
  const [rows, setRows] = useState<OrderView[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    supplierPortalService.listOrders()
      .then((data) => { if (alive) setRows(data); })
      .catch(() => { if (alive) setError('加载订单失败'); })
      .finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, []);

  return (
    <Card title="我的订单">
      {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
      <Table<OrderView>
        rowKey="id"
        loading={loading}
        dataSource={rows}
        pagination={false}
        columns={[
          { title: '采购单号', dataIndex: 'poNo' },
          { title: '订单金额', dataIndex: 'orderAmount', align: 'right',
            render: (v: number, r) => `${v} ${r.currencyCode}` },
          { title: '预计到达', dataIndex: 'eta' },
          { title: '状态', dataIndex: 'poStatus', render: (s: string) => <Tag color="blue">{s}</Tag> },
        ]}
      />
    </Card>
  );
}
