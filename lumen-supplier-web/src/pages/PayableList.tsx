import { useEffect, useState } from 'react';
import { Alert, Card, Table, Tag } from 'antd';
import { supplierPortalService } from '../services/supplierService';
import type { PayableView } from '../types/supplier';

/** 4.48 供应商应付对账只读列表（无写操作）. */
export default function PayableList() {
  const [rows, setRows] = useState<PayableView[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    supplierPortalService.listPayables()
      .then((data) => { if (alive) setRows(data); })
      .catch(() => { if (alive) setError('加载应付失败'); })
      .finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, []);

  return (
    <Card title="我的应付对账">
      {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
      <Table<PayableView>
        rowKey="id"
        loading={loading}
        dataSource={rows}
        pagination={false}
        columns={[
          { title: '应付单号', dataIndex: 'payableNo' },
          { title: '金额', dataIndex: 'amount', align: 'right',
            render: (v: number, r) => `${v} ${r.currencyCode}` },
          { title: '状态', dataIndex: 'status', render: (s: string) => <Tag color="blue">{s}</Tag> },
          { title: '付款时间', dataIndex: 'paidAt' },
        ]}
      />
    </Card>
  );
}
