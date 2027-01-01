/**
 * 4.60 — 客户门户报价详情页.
 *
 * 路由 `/quotations/:id`。加载详情；状态为 `SENT` 时自动 `markViewed`（SENT → VIEWED）；
 * 状态为 `SENT`/`VIEWED` 时可「接受报价」/「拒绝报价」（拒绝需填原因）。
 * 金额/利润等内部字段（costTotal/grossProfit）不在此页展示。
 */

import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Modal, Space, Spin, Table, Tag, Input, message } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate, useParams } from 'react-router-dom';
import {
  QUOTATION_STATUS_LABEL,
  portalQuotationService,
} from '../../services/portalQuotationService';
import type {
  PortalQuotationItemView,
  PortalQuotationView,
} from '../../services/portalQuotationService';

const itemColumns: ColumnsType<PortalQuotationItemView> = [
  { title: '费用类型', dataIndex: 'feeType', width: 120, render: (v) => v ?? '—' },
  { title: '费用名称', dataIndex: 'feeName', width: 160, render: (v) => v ?? '—' },
  { title: '计费方式', dataIndex: 'calcBasis', width: 100, render: (v) => v ?? '—' },
  { title: '数量', dataIndex: 'qty', width: 90, render: (v) => v ?? '—' },
  { title: '单价', dataIndex: 'unitPrice', width: 110, render: (v) => v ?? '—' },
  { title: '金额', dataIndex: 'amount', width: 110, render: (v) => v ?? '—' },
  { title: '币种', dataIndex: 'currencyCode', width: 80, render: (v) => v ?? '—' },
  { title: '来源', dataIndex: 'rateSource', width: 100, render: (v) => v ?? '—' },
];

const QuotationDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const quotationId = Number(id);
  const [quotation, setQuotation] = useState<PortalQuotationView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [rejectOpen, setRejectOpen] = useState(false);
  const [rejectReason, setRejectReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const detail = await portalQuotationService.getQuotation(quotationId);
      if (detail?.quotationStatus === 'SENT') {
        const viewed = await portalQuotationService.markViewed(quotationId);
        setQuotation(viewed ?? { ...detail, quotationStatus: 'VIEWED' });
      } else {
        setQuotation(detail);
      }
    } catch (e) {
      setError((e as { message?: string })?.message ?? '加载失败');
    } finally {
      setLoading(false);
    }
  }, [quotationId]);

  useEffect(() => {
    if (Number.isFinite(quotationId) && quotationId > 0) {
      void load();
    } else {
      setLoading(false);
      setError('无效的报价编号');
    }
  }, [quotationId, load]);

  const handleAccept = async () => {
    if (!quotation) return;
    setSubmitting(true);
    try {
      await portalQuotationService.accept(quotation.id);
      message.success('已接受报价');
      await load();
    } catch (e) {
      message.error((e as { message?: string })?.message ?? '接受报价失败');
    } finally {
      setSubmitting(false);
    }
  };

  const handleReject = async () => {
    if (!quotation) return;
    if (!rejectReason.trim()) {
      message.warning('请填写拒绝原因');
      return;
    }
    setSubmitting(true);
    try {
      await portalQuotationService.reject(quotation.id, rejectReason.trim());
      message.success('已拒绝报价');
      setRejectOpen(false);
      setRejectReason('');
      await load();
    } catch (e) {
      message.error((e as { message?: string })?.message ?? '拒绝报价失败');
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return <Spin spinning />;
  }

  if (error || !quotation) {
    return (
      <Card>
        <Alert type="error" message={error ?? '报价不存在'} showIcon />
        <Button style={{ marginTop: 16 }} onClick={() => navigate('/quotations')}>
          返回列表
        </Button>
      </Card>
    );
  }

  const actionable = quotation.quotationStatus === 'SENT' || quotation.quotationStatus === 'VIEWED';

  return (
    <div>
      <Card
        title={`报价详情 ${quotation.quotationNo ?? ''}`}
        extra={
          <Space>
            <Button onClick={() => navigate('/quotations')}>返回列表</Button>
            {actionable && (
              <Button type="primary" loading={submitting} onClick={handleAccept}>
                接受报价
              </Button>
            )}
            {actionable && (
              <Button danger loading={submitting} onClick={() => setRejectOpen(true)}>
                拒绝报价
              </Button>
            )}
          </Space>
        }
        style={{ marginBottom: 16 }}
      >
        <Descriptions bordered size="small" column={3}>
          <Descriptions.Item label="报价号">{quotation.quotationNo ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="状态">
            <Tag color="blue">
              {QUOTATION_STATUS_LABEL[quotation.quotationStatus] ?? quotation.quotationStatus ?? '—'}
            </Tag>
          </Descriptions.Item>
          <Descriptions.Item label="币种">{quotation.currencyCode ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="小计">{quotation.subtotalAmount ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="折扣">{quotation.discountAmount ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="总金额">{quotation.totalAmount ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="有效期至">
            {quotation.validUntil ? String(quotation.validUntil).replace('T', ' ') : '—'}
          </Descriptions.Item>
          <Descriptions.Item label="关联询价">{quotation.inquiryId ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="转委托单">{quotation.convertedOrderId ?? '—'}</Descriptions.Item>
        </Descriptions>
      </Card>

      <Card title="费用明细">
        <Table<PortalQuotationItemView>
          rowKey={(r, i) => String(r.id ?? i)}
          size="small"
          pagination={false}
          columns={itemColumns}
          dataSource={quotation.items ?? []}
          locale={{ emptyText: '暂无费用明细' }}
        />
      </Card>

      <Modal
        title="拒绝报价"
        open={rejectOpen}
        onOk={handleReject}
        onCancel={() => setRejectOpen(false)}
        confirmLoading={submitting}
        okText="确定拒绝"
        cancelText="取消"
      >
        <Input.TextArea
          rows={4}
          placeholder="请填写拒绝原因"
          value={rejectReason}
          onChange={(e) => setRejectReason(e.target.value)}
        />
      </Modal>
    </div>
  );
};

export default QuotationDetail;
