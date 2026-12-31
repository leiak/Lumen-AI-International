/**
 * Lumen Admin — 订舱详情（Iteration 4.22, T5）.
 *
 * 主表 + 箱货明细 + 状态动作（按 V48 的 BOOKING 状态机给按钮）：
 *   PENDING         → 提交（booking:submit）/ 取消订舱（booking:cancel，原因必填）
 *   APPLYING        → 回执（booking:acknowledge，确认号必填）/ 退舱 / 取消订舱
 *   BOOKED          → 确认舱位（booking:confirm）/ 退舱 / 取消订舱
 *   CONFIRMED       → 放舱（booking:allocate，舱位必填）/ 退舱 / 变更 / 取消订舱
 *   ALLOCATED       → 变更（booking:amend，原因必填）/ 取消订舱
 *   LOADED 及之后    → 只读
 * 前端只做按钮可见性，状态迁移合法性由后端状态机判定。
 *
 * 动作按钮文案刻意避开两字词（「取消订舱」而非「取消」），否则会与 Modal 的「取 消」撞车。
 */

import { App, Button, Descriptions, Form, Input, Modal, Space, Spin, Table, Tabs, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { bookingService } from '@/services/booking/booking';
import type { BookingCargoView, BookingView } from '@/services/booking/booking';
import BlTab from './tabs/BlTab';
import ContainerTab from './tabs/ContainerTab';
import SiTab from './tabs/SiTab';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待提交', color: 'default' },
  APPLYING: { text: '订舱中', color: 'processing' },
  BOOKED: { text: '已接单', color: 'blue' },
  CONFIRMED: { text: '舱位确认', color: 'cyan' },
  ALLOCATED: { text: '已放舱', color: 'geekblue' },
  CUTOFF_PASSED: { text: '已过截关', color: 'orange' },
  LOADED: { text: '已装船', color: 'green' },
  IN_TRANSIT: { text: '在途', color: 'green' },
  RETURNED: { text: '已退舱', color: 'red' },
  AMENDED: { text: '已变更', color: 'gold' },
  CANCELLED: { text: '已取消', color: 'red' },
  COMPLETED: { text: '已完成', color: 'default' },
};

type ReasonKind = 'RETURN' | 'AMEND' | 'CANCEL';

const REASON_META: Record<ReasonKind, { title: string; label: string; ok: string }> = {
  RETURN: { title: '退舱', label: '退舱原因', ok: '已退舱' },
  AMEND: { title: '订舱变更', label: '变更原因', ok: '已提交变更' },
  CANCEL: { title: '取消订舱', label: '取消原因', ok: '订舱已取消' },
};

const CANCELABLE = ['PENDING', 'APPLYING', 'BOOKED', 'CONFIRMED', 'ALLOCATED'];
const RETURNABLE = ['APPLYING', 'BOOKED', 'CONFIRMED'];
const AMENDABLE = ['CONFIRMED', 'ALLOCATED'];

export default function BookingDetailPage() {
  const { id } = useParams();
  const bookingId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<BookingView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [ackOpen, setAckOpen] = useState(false);
  const [allocateOpen, setAllocateOpen] = useState(false);
  const [reasonKind, setReasonKind] = useState<ReasonKind | null>(null);
  const [ackForm] = Form.useForm();
  const [allocateForm] = Form.useForm();
  const [reasonForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(bookingId)) return;
    setLoading(true);
    try {
      setData(await bookingService.get(bookingId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [bookingId]);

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

  const submitAck = async () => {
    const values = await ackForm.validateFields();
    await run(() => bookingService.acknowledge(bookingId, String(values.confirmNo)), '已登记承运人回执');
    setAckOpen(false);
    ackForm.resetFields();
  };

  const submitAllocate = async () => {
    const values = await allocateForm.validateFields();
    await run(() => bookingService.allocate(bookingId, String(values.allocatedSpace)), '已放舱');
    setAllocateOpen(false);
    allocateForm.resetFields();
  };

  const submitReason = async () => {
    if (!reasonKind) return;
    const values = await reasonForm.validateFields();
    const reason = String(values.reason);
    const fn =
      reasonKind === 'RETURN'
        ? () => bookingService.returned(bookingId, reason)
        : reasonKind === 'AMEND'
          ? () => bookingService.amend(bookingId, reason)
          : () => bookingService.cancel(bookingId, reason);
    await run(fn, REASON_META[reasonKind].ok);
    setReasonKind(null);
    reasonForm.resetFields();
  };

  const cargoColumns: ColumnsType<BookingCargoView> = [
    { title: '箱号', dataIndex: 'containerNo', width: 150, render: (v) => v ?? '—' },
    { title: '箱型', dataIndex: 'containerTypeCode', width: 90, render: (v) => v ?? '—' },
    { title: '数量', dataIndex: 'qty', width: 80, render: (v) => v ?? '—' },
    { title: '重量(KG)', dataIndex: 'weightKg', width: 110, render: (v) => v ?? '—' },
    { title: '体积(CBM)', dataIndex: 'volumeCbm', width: 110, render: (v) => v ?? '—' },
    { title: '货物描述', dataIndex: 'cargoDesc', render: (v) => v ?? '—' },
    {
      title: '危险品',
      dataIndex: 'isDangerous',
      width: 90,
      render: (v) => (v ? <Tag color="red">是</Tag> : '否'),
    },
    { title: 'UN No', dataIndex: 'unNo', width: 100, render: (v) => v ?? '—' },
  ];

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.bookingStatus ?? '';
  const statusMeta = STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const vessel = `${data?.vesselName ?? '—'} / ${data?.voyageNo ?? '—'}`;

  // 4.59：单证页签（按权限显示；无任何单证查看权限时不渲染 Tabs）
  const docTabs = [
    ...(access.canRead('bl:view')
      ? [{ key: 'bl', label: '提单 BL', children: <BlTab bookingId={bookingId} bookingStatus={status} /> }]
      : []),
    ...(access.canRead('si:view')
      ? [{ key: 'si', label: '补料 SI', children: <SiTab bookingId={bookingId} /> }]
      : []),
    ...(access.canRead('container:view')
      ? [{ key: 'container', label: '集装箱', children: <ContainerTab bookingId={bookingId} /> }]
      : []),
  ];

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/booking/bookings')}>返回列表</Button>
        {data?.orderId != null && access.canRead('order:view') && (
          <Button onClick={() => nav(`/orders/${data.orderId}`)}>查看委托单</Button>
        )}
        {status === 'PENDING' && access.canRead('booking:submit') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => bookingService.submit(bookingId), '已提交并外发')}
          >
            提交
          </Button>
        )}
        {status === 'APPLYING' && access.canRead('booking:acknowledge') && (
          <Button type="primary" onClick={() => setAckOpen(true)}>
            回执
          </Button>
        )}
        {status === 'BOOKED' && access.canRead('booking:confirm') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => bookingService.confirm(bookingId), '舱位已确认')}
          >
            确认舱位
          </Button>
        )}
        {status === 'CONFIRMED' && access.canRead('booking:allocate') && (
          <Button type="primary" onClick={() => setAllocateOpen(true)}>
            放舱
          </Button>
        )}
        {AMENDABLE.includes(status) && access.canRead('booking:amend') && (
          <Button onClick={() => setReasonKind('AMEND')}>变更</Button>
        )}
        {RETURNABLE.includes(status) && access.canRead('booking:return') && (
          <Button onClick={() => setReasonKind('RETURN')}>退舱</Button>
        )}
        {CANCELABLE.includes(status) && access.canRead('booking:cancel') && (
          <Button danger onClick={() => setReasonKind('CANCEL')}>
            取消订舱
          </Button>
        )}
      </Space>

      <Descriptions title="订舱单" bordered column={3} size="small">
        <Descriptions.Item label="订舱号">{data?.bookingNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="渠道">{data?.bookingChannel ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="承运人 ID">{data?.carrierId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="承运人确认号">{data?.bookingConfirmNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="船名 / 航次">{vessel}</Descriptions.Item>
        <Descriptions.Item label="起运港">{data?.originPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="目的港">{data?.destPort ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETD">{data?.etd ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETA">{data?.eta ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="截关时间">{data?.cutOffAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="VGM 截关">{data?.vgmCutOffAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="SI 截关">{data?.siCutOffAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="报关截关">{data?.customsCutOffAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="危申报截关">{data?.dgrCutOffAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="合约号">{data?.contractNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="舱位">{data?.allocatedSpace ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="请求幂等键">{data?.requestId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="网关尝试次数">{data?.gatewayAttempts ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="最近网关错误">{data?.lastGatewayError ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注">{data?.remark ?? '—'}</Descriptions.Item>
      </Descriptions>

      <div style={{ marginTop: 24 }}>
        <Table<BookingCargoView>
          rowKey={(r) => String(r.id ?? r.containerNo)}
          size="small"
          columns={cargoColumns}
          dataSource={data?.cargo ?? []}
          pagination={false}
          locale={{ emptyText: '暂无箱货明细' }}
        />
      </div>

      {docTabs.length > 0 && <Tabs style={{ marginTop: 24 }} items={docTabs} />}

      <Modal
        title="登记承运人回执"
        open={ackOpen}
        onCancel={() => setAckOpen(false)}
        onOk={() => void submitAck()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={ackForm} name="bookingAcknowledge" layout="vertical" preserve={false}>
          <Form.Item
            name="confirmNo"
            label="承运人确认号"
            rules={[{ required: true, message: '请填写承运人确认号' }]}
          >
            <Input />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="放舱"
        open={allocateOpen}
        onCancel={() => setAllocateOpen(false)}
        onOk={() => void submitAllocate()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={allocateForm} name="bookingAllocate" layout="vertical" preserve={false}>
          <Form.Item name="allocatedSpace" label="舱位" rules={[{ required: true, message: '请填写舱位' }]}>
            <Input placeholder="如 40HC x2" />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title={reasonKind ? REASON_META[reasonKind].title : ''}
        open={reasonKind !== null}
        onCancel={() => setReasonKind(null)}
        onOk={() => void submitReason()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={reasonForm} name="bookingReason" layout="vertical" preserve={false}>
          <Form.Item
            name="reason"
            label={reasonKind ? REASON_META[reasonKind].label : '原因'}
            rules={[{ required: true, message: '请填写原因' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
