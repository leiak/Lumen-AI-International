/**
 * 4.60 — 客户门户「我的报价」列表页（只读 + 详情入口）.
 *
 * 路由 `/quotations`。后端：
 *   GET /api/customer/quotations — 仅返回当前客户已发出可见的报价
 *   GET /api/customer/inquiries  — 当前客户的询价
 */

import React, { useEffect, useState } from 'react';
import { Alert, Button, Card, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate } from 'react-router-dom';
import {
  INQUIRY_STATUS_LABEL,
  QUOTATION_STATUS_LABEL,
  portalQuotationService,
} from '../../services/portalQuotationService';
import type { PortalInquiryView, PortalQuotationView } from '../../services/portalQuotationService';

const quotationColumns = (go: (id: number) => void): ColumnsType<PortalQuotationView> => [
  { title: '报价号', dataIndex: 'quotationNo', width: 180, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'quotationStatus',
    width: 120,
    render: (v: string) => <Tag color="blue">{QUOTATION_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  {
    title: '总金额',
    dataIndex: 'totalAmount',
    width: 120,
    render: (v) => (v === undefined || v === null ? '—' : v),
  },
  { title: '币种', dataIndex: 'currencyCode', width: 80, render: (v) => v ?? '—' },
  {
    title: '有效期至',
    dataIndex: 'validUntil',
    width: 180,
    render: (v) => (v ? String(v).replace('T', ' ') : '—'),
  },
  {
    title: '操作',
    key: 'action',
    width: 90,
    render: (_, row) => (
      <Button type="link" size="small" onClick={() => go(row.id)}>
        详情
      </Button>
    ),
  },
];

const inquiryColumns: ColumnsType<PortalInquiryView> = [
  { title: '询价号', dataIndex: 'inquiryNo', width: 180, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'inquiryStatus',
    width: 120,
    render: (v: string) => <Tag color="blue">{INQUIRY_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  { title: '起运港', dataIndex: 'originPort', width: 100, render: (v) => v ?? '—' },
  { title: '目的港', dataIndex: 'destPort', width: 100, render: (v) => v ?? '—' },
  { title: 'ETD', dataIndex: 'etd', width: 120, render: (v) => v ?? '—' },
  { title: '货物备妥日', dataIndex: 'cargoReadyDate', width: 120, render: (v) => v ?? '—' },
  {
    title: '紧急',
    dataIndex: 'urgentFlag',
    width: 80,
    render: (v: boolean | undefined) => (v ? <Tag color="red">加急</Tag> : '—'),
  },
];

const QuotationList: React.FC = () => {
  const navigate = useNavigate();
  const [quotations, setQuotations] = useState<PortalQuotationView[]>([]);
  const [inquiries, setInquiries] = useState<PortalInquiryView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError(null);
    Promise.all([
      portalQuotationService.listQuotations(),
      portalQuotationService.listInquiries(),
    ])
      .then(([qs, inqs]) => {
        if (!alive) return;
        setQuotations(qs ?? []);
        setInquiries(inqs ?? []);
      })
      .catch((e: { message?: string }) => {
        if (alive) setError(e?.message ?? '加载失败');
      })
      .finally(() => {
        if (alive) setLoading(false);
      });
    return () => {
      alive = false;
    };
  }, []);

  return (
    <div>
      {error && <Alert type="error" message={error} showIcon style={{ marginBottom: 16 }} />}
      <Spin spinning={loading}>
        <Card title="我的报价" style={{ marginBottom: 16 }}>
          <Table<PortalQuotationView>
            rowKey="id"
            size="small"
            pagination={false}
            columns={quotationColumns((id) => navigate(`/quotations/${id}`))}
            dataSource={quotations}
            locale={{ emptyText: '暂无报价' }}
          />
        </Card>
        <Card title="我的询价">
          <Table<PortalInquiryView>
            rowKey="id"
            size="small"
            pagination={false}
            columns={inquiryColumns}
            dataSource={inquiries}
            locale={{ emptyText: '暂无询价' }}
          />
        </Card>
      </Spin>
    </div>
  );
};

export default QuotationList;
