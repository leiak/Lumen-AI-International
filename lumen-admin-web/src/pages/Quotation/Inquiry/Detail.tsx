/**
 * Lumen Admin — 询价详情（Iteration 4.22, T3）.
 *
 * 动作按 V46 的 INQUIRY 状态机给按钮，状态迁移合法性仍由后端判定：
 *   PENDING_ASSIGN → 指派（inquiry:assign，填销售 ID）/ 撤回（inquiry:withdraw）
 *   ASSIGNED       → 接单（inquiry:accept）/ 转派（inquiry:forward，主管）
 *   QUOTING/QUOTED → 去创建报价（quotation:create）
 * 其余状态只读。
 */

import { App, Button, Descriptions, Form, InputNumber, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { inquiryService } from '@/services/quotation/inquiry';
import type { InquiryCargoView, InquiryView } from '@/services/quotation/inquiry';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING_ASSIGN: { text: '待分配', color: 'orange' },
  ASSIGNED: { text: '已分配', color: 'blue' },
  QUOTING: { text: '报价中', color: 'processing' },
  QUOTED: { text: '已报价', color: 'cyan' },
  ACCEPTED: { text: '已采纳', color: 'green' },
  REJECTED: { text: '已拒绝', color: 'red' },
  EXPIRED: { text: '已过期', color: 'default' },
  WITHDRAWN: { text: '已撤回', color: 'default' },
  CLOSED: { text: '已归档', color: 'default' },
};

export default function InquiryDetailPage() {
  const { id } = useParams();
  const inquiryId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<InquiryView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [assignOpen, setAssignOpen] = useState(false);
  const [assignForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(inquiryId)) return;
    setLoading(true);
    try {
      setData(await inquiryService.get(inquiryId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [inquiryId]);

  useEffect(() => {
    void load();
  }, [load]);

  const run = async (fn: () => Promise<unknown>, okText: string) => {
    setBusy(true);
    try {
      await fn();
      message.success(okText);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const submitAssign = async () => {
    const values = await assignForm.validateFields();
    await run(() => inquiryService.assign(inquiryId, Number(values.salesId)), '已指派销售');
    setAssignOpen(false);
    assignForm.resetFields();
  };

  const cargoColumns: ColumnsType<InquiryCargoView> = [
    { title: '品名(中)', dataIndex: 'cargoNameCn', render: (v) => v ?? '—' },
    { title: '品名(英)', dataIndex: 'cargoNameEn', render: (v) => v ?? '—' },
    { title: 'HS 编码', dataIndex: 'hsCode', width: 120, render: (v) => v ?? '—' },
    { title: '包装', dataIndex: 'pkgType', width: 90, render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 90, render: (v) => v ?? '—' },
    { title: '单位', dataIndex: 'unit', width: 80, render: (v) => v ?? '—' },
    { title: '重量(KG)', dataIndex: 'weightKg', width: 110, render: (v) => v ?? '—' },
    { title: '体积(CBM)', dataIndex: 'volumeCbm', width: 110, render: (v) => v ?? '—' },
    { title: '备注', dataIndex: 'remark', render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.inquiryStatus ?? '';
  const statusMeta = STATUS_LABEL[status] ?? { text: status, color: 'default' };

  return (
    <div>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/quotation/inquiries')}>返回列表</Button>
        {status === 'PENDING_ASSIGN' && access.canRead('inquiry:assign') && (
          <Button type="primary" onClick={() => setAssignOpen(true)}>
            指派
          </Button>
        )}
        {status === 'PENDING_ASSIGN' && access.canRead('inquiry:withdraw') && (
          <Button danger loading={busy} onClick={() => void run(() => inquiryService.withdraw(inquiryId), '询价已撤回')}>
            撤回
          </Button>
        )}
        {status === 'ASSIGNED' && access.canRead('inquiry:accept') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => inquiryService.accept(inquiryId), '已接单，进入报价')}
          >
            接单
          </Button>
        )}
        {status === 'ASSIGNED' && access.canRead('inquiry:forward') && (
          <Button loading={busy} onClick={() => void run(() => inquiryService.forward(inquiryId), '已转派')}>
            转派
          </Button>
        )}
        {(status === 'QUOTING' || status === 'QUOTED') && access.canRead('quotation:create') && (
          <Button type="primary" onClick={() => nav(`/quotation/quotations?inquiryId=${inquiryId}`)}>
            去创建报价
          </Button>
        )}
      </Space>

      <Descriptions title="询价单" bordered column={3} size="small">
        <Descriptions.Item label="询价号">{data?.inquiryNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="客户 ID">{data?.customerId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="起运港">{data?.originPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="目的港">{data?.destPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETD">{data?.etd ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="货好日期">{data?.cargoReadyDate ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="SLA 到期">{data?.slaDueAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="已响应时间">{data?.respondedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="负责销售 ID">{data?.assignedSalesId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="加急">{data?.urgentFlag ? '是' : '否'}</Descriptions.Item>
        <Descriptions.Item label="备注">{data?.remark ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<InquiryCargoView>
          rowKey={(r) => String(r.id ?? Math.random())}
          size="small"
          columns={cargoColumns}
          dataSource={data?.cargo ?? []}
          pagination={false}
          locale={{ emptyText: '暂无货物明细' }}
        />
      </div>

      <Modal
        title="指派销售"
        open={assignOpen}
        onCancel={() => setAssignOpen(false)}
        onOk={() => void submitAssign()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={assignForm} name="quotationInquiryAssign" layout="vertical" preserve={false}>
          <Form.Item
            name="salesId"
            label="销售 ID"
            rules={[{ required: true, message: '请填写销售 ID' }]}
          >
            <InputNumber min={1} style={{ width: 200 }} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
