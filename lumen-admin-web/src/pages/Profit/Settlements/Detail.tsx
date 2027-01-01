/**
 * pages/Profit/Settlements/Detail — 分润结算单详情（Iteration 4.63）.
 *
 * 锁定动作：DRAFT「确认对账」（profit:settlement:confirm）；CONFIRMED「登记付款」
 * （profit:settlement:pay，paymentRef 必填）；DRAFT/CONFIRMED「取消结算」
 * （profit:settlement:cancel，reason 必填，取消释放明细可重结算）；PAID 只读。
 */

import { App, Button, Descriptions, Form, Input, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { SETTLEMENT_PERMS, settlementService } from '@/services/profit/profit';
import type { SettlementLineVO, SettlementVO } from '@/services/profit/profit';

const PARTNER_TYPE_LABEL: Record<string, string> = {
  CARRIER: '承运商',
  SALES: '销售',
};

const SETTLE_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  CONFIRMED: { text: '已确认', color: 'processing' },
  PAID: { text: '已付款', color: 'success' },
  CANCELLED: { text: '已取消', color: 'error' },
};

type ModalKind = 'pay' | 'cancel';

export default function ProfitSettlementDetailPage() {
  const { id } = useParams<{ id: string }>();
  const nav = useNavigate();
  const { message } = App.useApp();
  const access = useAccess();
  const [detail, setDetail] = useState<SettlementVO | null>(null);
  const [loading, setLoading] = useState(true);
  const [modal, setModal] = useState<ModalKind | null>(null);
  const [saving, setSaving] = useState(false);
  const [form] = Form.useForm();

  const ticketId = Number(id);

  const load = useCallback(async () => {
    if (!Number.isFinite(ticketId)) {
      setLoading(false);
      return;
    }
    setLoading(true);
    try {
      const d = await settlementService.get(ticketId);
      setDetail(d);
    } catch {
      setDetail(null);
    } finally {
      setLoading(false);
    }
  }, [ticketId]);

  useEffect(() => {
    if (access.canRead(SETTLEMENT_PERMS.view)) {
      void load();
    } else {
      setLoading(false);
    }
  }, [access.canRead, load]);

  if (!access.canRead(SETTLEMENT_PERMS.view)) {
    return (
      <div style={{ padding: 24 }}>
        <Result403 />
      </div>
    );
  }

  if (loading) {
    return (
      <div style={{ padding: 24 }}>
        <Spin />
      </div>
    );
  }

  if (!detail) {
    return (
      <div style={{ padding: 24 }}>
        <Button onClick={() => nav('/profit/settlements')}>返回列表</Button>
        <h3 style={{ marginTop: 16 }}>结算单不存在或已被删除</h3>
      </div>
    );
  }

  const status = detail.status;
  const statusMeta = SETTLE_STATUS_LABEL[status] ?? { text: status, color: 'default' };

  const actions: ReactNode[] = [];
  if (status === 'DRAFT' && access.canRead(SETTLEMENT_PERMS.confirm)) {
    actions.push(
      <Button
        key="confirm"
        type="primary"
        onClick={() =>
          void (async () => {
            try {
              await settlementService.confirm(ticketId);
              message.success('对账确认完成');
              await load();
            } catch {
              /* 拦截器已提示 */
            }
          })()
        }
      >
        确认对账
      </Button>,
    );
  }
  if (status === 'CONFIRMED' && access.canRead(SETTLEMENT_PERMS.pay)) {
    actions.push(
      <Button
        key="pay"
        type="primary"
        onClick={() => {
          form.resetFields();
          setModal('pay');
        }}
      >
        登记付款
      </Button>,
    );
  }
  if ((status === 'DRAFT' || status === 'CONFIRMED') && access.canRead(SETTLEMENT_PERMS.cancel)) {
    actions.push(
      <Button
        key="cancel"
        danger
        onClick={() => {
          form.resetFields();
          setModal('cancel');
        }}
      >
        取消结算
      </Button>,
    );
  }

  const handleOk = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      if (modal === 'pay') {
        await settlementService.pay(ticketId, String(values.paymentRef).trim());
        message.success('付款已登记');
      } else if (modal === 'cancel') {
        await settlementService.cancel(ticketId, String(values.reason).trim());
        message.success('结算单已取消');
      }
      setModal(null);
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const lineColumns: ColumnsType<SettlementLineVO> = [
    { title: '快照单号', dataIndex: 'snapshotNo' },
    { title: '委托单ID', dataIndex: 'orderId' },
    {
      title: '分润基数',
      dataIndex: 'shareBase',
      render: (v) => Number(v ?? 0).toFixed(2),
    },
    {
      title: '比例',
      dataIndex: 'shareRate',
      render: (v) => `${(Number(v ?? 0) * 100).toFixed(2)}%`,
    },
    {
      title: '分润金额',
      dataIndex: 'shareAmount',
      render: (v) => Number(v ?? 0).toFixed(2),
    },
    { title: '币种', dataIndex: 'currencyCode' },
  ];

  return (
    <div style={{ padding: 24 }}>
      <Space style={{ marginBottom: 16 }}>
        <Button onClick={() => nav('/profit/settlements')}>返回列表</Button>
        <h2 style={{ margin: 0 }}>{detail.settlementNo}</h2>
        <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        <Space>{actions}</Space>
      </Space>

      <Descriptions bordered size="small" column={2} style={{ marginBottom: 16 }}>
        <Descriptions.Item label="合作方类型">
          {PARTNER_TYPE_LABEL[detail.partnerType] ?? detail.partnerType}
        </Descriptions.Item>
        <Descriptions.Item label="合作方ID">{detail.partnerId}</Descriptions.Item>
        <Descriptions.Item label="涉及快照数">{detail.snapshotCount ?? 0}</Descriptions.Item>
        <Descriptions.Item label="分润合计">
          {Number(detail.shareTotal ?? 0).toFixed(2)} {detail.currencyCode ?? 'CNY'}
        </Descriptions.Item>
        <Descriptions.Item label="对账确认">
          {detail.confirmedAt ? `${detail.confirmedAt}（by ${detail.confirmedBy ?? '—'}）` : '—'}
        </Descriptions.Item>
        <Descriptions.Item label="付款凭证">{detail.paymentRef ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="付款时间">{detail.paidAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="创建时间">{detail.createdAt ?? '—'}</Descriptions.Item>
        {detail.cancelReason ? (
          <Descriptions.Item label="取消原因" span={2}>
            {detail.cancelReason}
          </Descriptions.Item>
        ) : null}
      </Descriptions>

      <Table<SettlementLineVO>
        rowKey="id"
        size="small"
        bordered
        columns={lineColumns}
        dataSource={detail.lines ?? []}
        pagination={false}
      />

      <Modal
        title={modal === 'pay' ? '登记付款' : '取消分润结算'}
        open={modal !== null}
        onCancel={() => setModal(null)}
        onOk={() => void handleOk()}
        confirmLoading={saving}
        destroyOnClose
      >
        <Form form={form} name="profitSettlementAction" layout="vertical" preserve={false}>
          {modal === 'pay' ? (
            <Form.Item
              name="paymentRef"
              label="付款凭证号"
              rules={[{ required: true, message: '请填写付款凭证号' }]}
            >
              <Input maxLength={64} placeholder="如：BK-2027-0001" />
            </Form.Item>
          ) : (
            <Form.Item
              name="reason"
              label="取消原因"
              rules={[{ required: true, message: '请填写取消原因' }]}
            >
              <Input.TextArea rows={3} maxLength={500} />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </div>
  );
}

function Result403() {
  return (
    <div style={{ padding: 24 }}>
      <h2>无权访问</h2>
      <p>{`当前账号缺少 ${SETTLEMENT_PERMS.view} 权限`}</p>
    </div>
  );
}
