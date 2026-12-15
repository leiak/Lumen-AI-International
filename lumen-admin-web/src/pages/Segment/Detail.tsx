/**
 * Lumen Admin — 运输段详情（Iteration 4.24, T3）.
 *
 * V51 的 SEGMENT 状态机逐格渲染（规格 §3.1）：
 *   PENDING → 提货(pick) / 取消(cancel)
 *   PICKED → 发运(depart)
 *   IN_TRANSIT → 更新在途(update) / 到港(arrive)
 *   ARRIVED → 交付(deliver)
 *   EXCEPTION → 恢复在途(resume)
 * `exception` 三条守卫为 system，无按钮；DELIVERED / CANCELLED 为终态。
 * 段间交接不随状态变（常驻）；交接责任链用现有 trace 端点，只读展示。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Select, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { segmentService } from '@/services/segment/segment';
import type { HandoverView, OverallView, SegmentView } from '@/services/segment/segment';
import { SEGMENT_MODE_LABEL, SEGMENT_STATUS_LABEL } from '@/pages/Segment/List';

const OVERALL_STATUS_LABEL: Record<string, string> = {
  PENDING: '待发运',
  PARTIAL: '部分送达',
  IN_TRANSIT: '在途中',
  DELIVERED: '全部送达',
  EXCEPTION: '存在异常',
};

const RESPONSIBLE_PARTY_LABEL: Record<string, string> = {
  CARRIER: '承运人',
  SHIPPER: '托运人',
  CONSIGNEE: '收货人',
  HUB: '中转枢纽',
  CUSTOMS: '海关',
};

/** action → 按钮文案，逐格对应 V51 的合法出边。 */
const ACTIONS: Record<string, { status: string; label: string; action: string }[]> = {
  PENDING: [{ status: 'PENDING', label: '提货', action: 'pick' }],
  PICKED: [{ status: 'PICKED', label: '发运', action: 'depart' }],
  IN_TRANSIT: [
    { status: 'IN_TRANSIT', label: '更新在途', action: 'update' },
    { status: 'IN_TRANSIT', label: '到港', action: 'arrive' },
  ],
  ARRIVED: [{ status: 'ARRIVED', label: '交付', action: 'deliver' }],
  EXCEPTION: [{ status: 'EXCEPTION', label: '恢复在途', action: 'resume' }],
};

export default function SegmentDetailPage() {
  const { id } = useParams();
  const segmentId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<SegmentView | null>(null);
  const [overall, setOverall] = useState<OverallView | null>(null);
  const [handovers, setHandovers] = useState<HandoverView[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [handoverOpen, setHandoverOpen] = useState(false);
  const [traceModal, setTraceModal] = useState<string[] | null>(null);
  const [cancelForm] = Form.useForm();
  const [handoverForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(segmentId)) return;
    setLoading(true);
    try {
      const view = await segmentService.get(segmentId);
      setData(view);
      const [over, rows] = await Promise.all([
        segmentService.overall(view.orderId ?? 0),
        segmentService.handoversByOrder(view.orderId ?? 0),
      ]);
      setOverall(over);
      setHandovers(rows ?? []);
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [segmentId]);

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

  const showTrace = async (handoverId: number) => {
    try {
      const view = await segmentService.trace(handoverId);
      setTraceModal(view.chain ?? []);
    } catch {
      /* 拦截器已提示 */
    }
  };

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.segmentStatus ?? '';
  const statusMeta = SEGMENT_STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const actions = ACCESSIBLE_ACTIONS(status, access.canRead('segment:advance'));

  const handoverColumns: ColumnsType<HandoverView> = [
    { title: '交接 ID', dataIndex: 'id', width: 100 },
    { title: '类型', dataIndex: 'handoverType', width: 120, render: (v) => v ?? '—' },
    { title: '地点', dataIndex: 'location', width: 140, render: (v) => v ?? '—' },
    {
      title: '责任方',
      dataIndex: 'responsibilityParty',
      width: 110,
      render: (v) => RESPONSIBLE_PARTY_LABEL[v ?? ''] ?? (v ?? '—'),
    },
    {
      title: '操作',
      width: 100,
      render: (_, row) => (
        <Button type="link" onClick={() => void showTrace(row.id)}>
          责任链
        </Button>
      ),
    },
  ];

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/segment/segments')}>返回列表</Button>
        {actions.map((a) => (
          <Button
            key={a.action}
            type={a.action === 'deliver' ? 'primary' : 'default'}
            loading={busy}
            onClick={() => void run(() => segmentService.advance(segmentId, { action: a.action }), a.label)}
          >
            {a.label}
          </Button>
        ))}
        {status === 'PENDING' && access.canRead('segment:cancel') && (
          <Button danger onClick={() => setCancelOpen(true)}>
            取消
          </Button>
        )}
        {access.canRead('segment:handover') && (
          <Button onClick={() => setHandoverOpen(true)}>段间交接</Button>
        )}
      </Space>

      <Descriptions title="运输段" bordered column={3} size="small">
        <Descriptions.Item label="段号">{data?.segmentNoLabel ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="运输模式">
          {SEGMENT_MODE_LABEL[data?.segmentMode ?? ''] ?? (data?.segmentMode ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="段序号">{data?.segmentNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="承运人 ID">{data?.carrierId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="起点 ID">{data?.originId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="终点 ID">{data?.destId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETD">{data?.etd ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="ETA">{data?.eta ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注" span={2}>
          {data?.remark ?? '—'}
        </Descriptions.Item>
      </Descriptions>

      {overall && (
        <Descriptions title="整体联运状态" bordered column={4} size="small" style={{ marginTop: 16 }}>
          <Descriptions.Item label="状态">
            <Tag color="blue">{OVERALL_STATUS_LABEL[overall.overallStatus ?? ''] ?? overall.overallStatus ?? '—'}</Tag>
          </Descriptions.Item>
          <Descriptions.Item label="总段数">{overall.totalSegments ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="已送达">{overall.deliveredSegments ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="异常段">{overall.exceptionSegments ?? '—'}</Descriptions.Item>
        </Descriptions>
      )}

      <Table<HandoverView>
        style={{ marginTop: 16 }}
        rowKey="id"
        title={() => '段间交接记录'}
        columns={handoverColumns}
        dataSource={handovers}
        pagination={false}
        size="small"
        locale={{ emptyText: '无交接记录' }}
      />

      <Modal
        title="取消运输段"
        open={cancelOpen}
        onCancel={() => setCancelOpen(false)}
        onOk={async () => {
          const values = await cancelForm.validateFields();
          await run(() => segmentService.cancel(segmentId, String(values.reason)), '已取消');
          setCancelOpen(false);
          cancelForm.resetFields();
        }}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={cancelForm} name="segmentCancelForm" layout="vertical" preserve={false}>
          <Form.Item name="reason" label="取消原因" rules={[{ required: true, message: '请填写原因' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="段间交接登记"
        open={handoverOpen}
        onCancel={() => setHandoverOpen(false)}
        onOk={async () => {
          const values = await handoverForm.validateFields();
          await run(
            () => segmentService.handover({ ...values, orderId: data?.orderId, fromSegmentId: segmentId }),
            '交接已登记',
          );
          setHandoverOpen(false);
          handoverForm.resetFields();
        }}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={handoverForm} name="segmentHandoverForm" layout="vertical" preserve={false}>
          <Form.Item name="toSegmentId" label="目标段 ID" rules={[{ required: true, message: '请填写目标段 ID' }]}>
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="handoverType" label="交接类型" rules={[{ required: true }]}>
            <Select options={[{ value: 'TRANSFER', label: '转运' }, { value: 'DELIVERY', label: '交付' }]} />
          </Form.Item>
          <Form.Item name="location" label="交接地点">
            <Input />
          </Form.Item>
          <Form.Item name="responsibilityParty" label="责任方">
            <Select
              allowClear
              options={Object.entries(RESPONSIBLE_PARTY_LABEL).map(([value, label]) => ({ value, label }))}
            />
          </Form.Item>
          <Form.Item name="docNo" label="交接单号">
            <Input />
          </Form.Item>
        </Form>
      </Modal>

      <Modal title="交接责任链" open={traceModal !== null} onCancel={() => setTraceModal(null)} footer={null}>
        {traceModal?.join(' → ') ?? '—'}
      </Modal>
    </div>
  );
}

function ACCESSIBLE_ACTIONS(status: string, canAdvance: boolean) {
  if (!canAdvance) return [];
  return ACTIONS[status] ?? [];
}
