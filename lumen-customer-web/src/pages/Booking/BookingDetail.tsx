/**
 * 4.60 — 客户门户订舱详情页（订舱只读 + 提单/补料/集装箱只读页签）.
 *
 * 路由 `/bookings/:id`。后端 `CustomerBookingController`：
 *   GET /customer/bookings/{id}
 *   GET /customer/bookings/{id}/bls | /sis | /containers
 * 提单页签在 `PENDING_CONFIRM` 时提供「确认提单」「驳回提单」（既有 CustomerBlController）；
 * 补料/集装箱页签纯只读。
 */

import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Input,
  Modal,
  Space,
  Spin,
  Table,
  Tabs,
  Tag,
  message,
} from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useNavigate, useParams } from 'react-router-dom';
import {
  BL_STATUS_LABEL,
  BL_TYPE_LABEL,
  BOOKING_CHANNEL_LABEL,
  BOOKING_STATUS_LABEL,
  CONTAINER_STATUS_LABEL,
  SI_STATUS_LABEL,
  VGM_METHOD_LABEL,
  portalBookingService,
} from '../../services/portalBookingService';
import type {
  PortalBlView,
  PortalBookingCargoView,
  PortalBookingView,
  PortalContainerView,
  PortalSiView,
} from '../../services/portalBookingService';

const cargoColumns: ColumnsType<PortalBookingCargoView> = [
  { title: '柜号', dataIndex: 'containerNo', width: 120, render: (v) => v ?? '—' },
  { title: '箱型', dataIndex: 'containerTypeCode', width: 80, render: (v) => v ?? '—' },
  { title: '件数', dataIndex: 'qty', width: 80, render: (v) => v ?? '—' },
  { title: '重量(KG)', dataIndex: 'weightKg', width: 100, render: (v) => v ?? '—' },
  { title: '体积(CBM)', dataIndex: 'volumeCbm', width: 100, render: (v) => v ?? '—' },
  { title: '货描', dataIndex: 'cargoDesc', ellipsis: true, render: (v) => v ?? '—' },
  {
    title: '危险品',
    dataIndex: 'isDangerous',
    width: 80,
    render: (v: boolean | undefined) => (v ? <Tag color="red">是</Tag> : '否'),
  },
  { title: 'UN 号', dataIndex: 'unNo', width: 100, render: (v) => v ?? '—' },
];

const siColumns: ColumnsType<PortalSiView> = [
  { title: '补料号', dataIndex: 'siNo', width: 160, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'siStatus',
    width: 100,
    render: (v: string) => <Tag color="blue">{SI_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  { title: 'VGM 重量(KG)', dataIndex: 'vgmWeightKg', width: 120, render: (v) => v ?? '—' },
  {
    title: 'VGM 方法',
    dataIndex: 'vgmMethod',
    width: 90,
    render: (v: string) => VGM_METHOD_LABEL[v] ?? v ?? '—',
  },
  { title: 'VGM 证书号', dataIndex: 'vgmCertNo', width: 140, render: (v) => v ?? '—' },
  {
    title: '危险品',
    dataIndex: 'isDangerous',
    width: 80,
    render: (v: boolean | undefined) => (v ? <Tag color="red">是</Tag> : '否'),
  },
  { title: '驳回原因', dataIndex: 'rejectReason', ellipsis: true, render: (v) => v ?? '—' },
];

const containerColumns: ColumnsType<PortalContainerView> = [
  { title: '柜号', dataIndex: 'containerNo', width: 130, render: (v) => v ?? '—' },
  { title: '箱型', dataIndex: 'containerTypeCode', width: 80, render: (v) => v ?? '—' },
  { title: '封号', dataIndex: 'sealNo', width: 100, render: (v) => v ?? '—' },
  {
    title: '状态',
    dataIndex: 'currentStatus',
    width: 110,
    render: (v: string) => <Tag color="blue">{CONTAINER_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
  },
  { title: '关联提单', dataIndex: 'blId', width: 90, render: (v) => (v ? `#${v}` : '—') },
  { title: '船名', dataIndex: 'vesselName', width: 140, render: (v) => v ?? '—' },
  { title: '航次', dataIndex: 'voyageNo', width: 90, render: (v) => v ?? '—' },
  { title: 'ETD', dataIndex: 'etd', width: 110, render: (v) => v ?? '—' },
  { title: 'ETA', dataIndex: 'eta', width: 110, render: (v) => v ?? '—' },
];

const BookingDetail: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const bookingId = Number(id);
  const [booking, setBooking] = useState<PortalBookingView | null>(null);
  const [bls, setBls] = useState<PortalBlView[]>([]);
  const [sis, setSis] = useState<PortalSiView[]>([]);
  const [containers, setContainers] = useState<PortalContainerView[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [returnTarget, setReturnTarget] = useState<PortalBlView | null>(null);
  const [returnReason, setReturnReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const loadDocs = useCallback(async () => {
    const [blList, siList, cList] = await Promise.all([
      portalBookingService.listBls(bookingId),
      portalBookingService.listSis(bookingId),
      portalBookingService.listContainers(bookingId),
    ]);
    setBls(blList ?? []);
    setSis(siList ?? []);
    setContainers(cList ?? []);
  }, [bookingId]);

  useEffect(() => {
    let alive = true;
    if (!Number.isFinite(bookingId) || bookingId <= 0) {
      setLoading(false);
      setError('无效的订舱编号');
      return;
    }
    setLoading(true);
    setError(null);
    Promise.all([
      portalBookingService.detail(bookingId),
      portalBookingService.listBls(bookingId),
      portalBookingService.listSis(bookingId),
      portalBookingService.listContainers(bookingId),
    ])
      .then(([detail, blList, siList, cList]) => {
        if (!alive) return;
        setBooking(detail);
        setBls(blList ?? []);
        setSis(siList ?? []);
        setContainers(cList ?? []);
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
  }, [bookingId]);

  const handleConfirmBl = async (row: PortalBlView) => {
    setSubmitting(true);
    try {
      await portalBookingService.confirmBl(row.id);
      message.success('已确认提单');
      await loadDocs();
    } catch (e) {
      message.error((e as { message?: string })?.message ?? '确认提单失败');
    } finally {
      setSubmitting(false);
    }
  };

  const handleReturnBl = async () => {
    if (!returnTarget) return;
    if (!returnReason.trim()) {
      message.warning('请填写驳回原因');
      return;
    }
    setSubmitting(true);
    try {
      await portalBookingService.returnBl(returnTarget.id, returnReason.trim());
      message.success('已驳回提单');
      setReturnTarget(null);
      setReturnReason('');
      await loadDocs();
    } catch (e) {
      message.error((e as { message?: string }).message ?? '驳回提单失败');
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return <Spin spinning />;
  }

  if (error || !booking) {
    return (
      <Card>
        <Alert type="error" message={error ?? '订舱不存在'} showIcon />
        <Button style={{ marginTop: 16 }} onClick={() => navigate('/bookings')}>
          返回列表
        </Button>
      </Card>
    );
  }

  const blColumns: ColumnsType<PortalBlView> = [
    { title: '提单号', dataIndex: 'blNo', width: 160, render: (v) => v ?? '—' },
    {
      title: '类型',
      dataIndex: 'blType',
      width: 100,
      render: (v: string) => BL_TYPE_LABEL[v] ?? v ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'blStatus',
      width: 120,
      render: (v: string) => <Tag color="blue">{BL_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
    },
    { title: '放单类型', dataIndex: 'releaseType', width: 100, render: (v) => v ?? '—' },
    { title: '贸易条款', dataIndex: 'freightTerm', width: 100, render: (v) => v ?? '—' },
    { title: '正本份数', dataIndex: 'originalCopies', width: 90, render: (v) => v ?? '—' },
    { title: '签发日期', dataIndex: 'issueDate', width: 110, render: (v) => v ?? '—' },
    {
      title: '操作',
      key: 'action',
      width: 170,
      render: (_, row) =>
        row.blStatus === 'PENDING_CONFIRM' ? (
          <Space>
            <Button
              type="link"
              size="small"
              loading={submitting}
              onClick={() => handleConfirmBl(row)}
            >
              确认提单
            </Button>
            <Button type="link" size="small" danger onClick={() => setReturnTarget(row)}>
              驳回提单
            </Button>
          </Space>
        ) : (
          '—'
        ),
    },
  ];

  return (
    <div>
      <Card
        title={`订舱详情 ${booking.bookingNo ?? ''}`}
        extra={<Button onClick={() => navigate('/bookings')}>返回列表</Button>}
        style={{ marginBottom: 16 }}
      >
        <Descriptions bordered size="small" column={3}>
          <Descriptions.Item label="订舱号">{booking.bookingNo ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="状态">
            <Tag color="blue">
              {BOOKING_STATUS_LABEL[booking.bookingStatus] ?? booking.bookingStatus ?? '—'}
            </Tag>
          </Descriptions.Item>
          <Descriptions.Item label="渠道">
            {BOOKING_CHANNEL_LABEL[booking.bookingChannel ?? ''] ?? booking.bookingChannel ?? '—'}
          </Descriptions.Item>
          <Descriptions.Item label="确认号">{booking.bookingConfirmNo ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="船名">{booking.vesselName ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="航次">{booking.voyageNo ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="起运港">{booking.originPort ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="目的港">{booking.destPort ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="合同号">{booking.contractNo ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="ETD">{booking.etd ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="ETA">{booking.eta ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="放舱信息">{booking.allocatedSpace ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="截关时间">
            {booking.cutOffAt ? String(booking.cutOffAt).replace('T', ' ') : '—'}
          </Descriptions.Item>
          <Descriptions.Item label="VGM 截关">
            {booking.vgmCutOffAt ? String(booking.vgmCutOffAt).replace('T', ' ') : '—'}
          </Descriptions.Item>
          <Descriptions.Item label="SI 截关">
            {booking.siCutOffAt ? String(booking.siCutOffAt).replace('T', ' ') : '—'}
          </Descriptions.Item>
          <Descriptions.Item label="备注" span={3}>
            {booking.remark ?? '—'}
          </Descriptions.Item>
        </Descriptions>
      </Card>

      <Card title="箱货信息" style={{ marginBottom: 16 }}>
        <Table<PortalBookingCargoView>
          rowKey={(r, i) => String(r.id ?? i)}
          size="small"
          pagination={false}
          columns={cargoColumns}
          dataSource={booking.cargo ?? []}
          locale={{ emptyText: '暂无箱货信息' }}
        />
      </Card>

      <Card>
        <Tabs
          defaultActiveKey="bl"
          items={[
            {
              key: 'bl',
              label: '提单 BL',
              children: (
                <Table<PortalBlView>
                  rowKey="id"
                  size="small"
                  pagination={false}
                  columns={blColumns}
                  dataSource={bls}
                  locale={{ emptyText: '暂无提单' }}
                />
              ),
            },
            {
              key: 'si',
              label: '补料 SI',
              children: (
                <Table<PortalSiView>
                  rowKey="id"
                  size="small"
                  pagination={false}
                  columns={siColumns}
                  dataSource={sis}
                  locale={{ emptyText: '暂无补料' }}
                />
              ),
            },
            {
              key: 'container',
              label: '集装箱',
              children: (
                <Table<PortalContainerView>
                  rowKey="id"
                  size="small"
                  pagination={false}
                  columns={containerColumns}
                  dataSource={containers}
                  locale={{ emptyText: '暂无集装箱' }}
                />
              ),
            },
          ]}
        />
      </Card>

      <Modal
        title="驳回提单"
        open={returnTarget !== null}
        onOk={handleReturnBl}
        onCancel={() => setReturnTarget(null)}
        confirmLoading={submitting}
        okText="确定驳回"
        cancelText="取消"
      >
        <Input.TextArea
          rows={4}
          placeholder="请填写驳回原因"
          value={returnReason}
          onChange={(e) => setReturnReason(e.target.value)}
        />
      </Modal>
    </div>
  );
};

export default BookingDetail;
