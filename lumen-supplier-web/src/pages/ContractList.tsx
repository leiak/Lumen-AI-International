import { useEffect, useState } from 'react';
import { Alert, Card, Table, Tag } from 'antd';
import { supplierPortalService } from '../services/supplierService';
import type { ContractView } from '../types/supplier';

/** 4.48 供应商合同只读列表（无写操作）. */
export default function ContractList() {
  const [rows, setRows] = useState<ContractView[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    supplierPortalService.listContracts()
      .then((data) => { if (alive) setRows(data); })
      .catch(() => { if (alive) setError('加载合同失败'); })
      .finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, []);

  return (
    <Card title="我的合同">
      {error && <Alert type="error" message={error} style={{ marginBottom: 16 }} />}
      <Table<ContractView>
        rowKey="id"
        loading={loading}
        dataSource={rows}
        pagination={false}
        columns={[
          { title: '合同编号', dataIndex: 'contractNo' },
          { title: '合同金额', dataIndex: 'contractAmount', align: 'right',
            render: (v: number, r) => `${v} ${r.currencyCode}` },
          { title: '生效日', dataIndex: 'validFrom' },
          { title: '到期日', dataIndex: 'validTo' },
          { title: '状态', dataIndex: 'status', render: (s: string) => <Tag color="blue">{s}</Tag> },
        ]}
      />
    </Card>
  );
}
