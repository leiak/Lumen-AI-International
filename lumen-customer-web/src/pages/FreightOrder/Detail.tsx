/**
 * 4.6 / 4.7 / 4.8 — 门户端货运委托单详情。
 *
 * 客户能做的动作有三个: 编辑 (4.7 起, 门户端是「DRAFT **且门户自建**」)、
 * 确认 (PENDING_CONFIRM → CONFIRMED) 与 取消 (DRAFT / PENDING_CONFIRM → CANCELLED)。
 *
 * <p>**按钮显隐由后端说了算, 前端不自己判断状态机** —— 确认 / 取消看后端返回的
 * `allowedNextStates`; **编辑看后端返回的 `editable`** (门户端是「DRAFT **且门户自建**」
 * 为 true; 管理端口径是 DRAFT / PENDING_CONFIRM 两态, 门户端被后端收窄)。
 * 前端自己判状态就等于在前端复制一份状态口径, 漏改就会出现
 * 「亮着编辑按钮、点下去 409」。
 *
 * <p>4.8 起还多一条「**我方代建**」的单的提示 (见 `adminCreated`) —— 客户自助编辑
 * 会把我方填的供应商与成本额永久抹掉, 这类单客户改不了, 要告诉客户该找谁。
 */

import React, { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Input,
  Modal,
  Spin,
  Table,
  message,
} from 'antd';
import { useNavigate, useParams } from 'react-router-dom';
import { portalFreightOrderService } from '../../services/portalFreightOrderService';
import type {
  FreightOrderCargo,
  FreightOrderDetail,
  FreightOrderServiceItem,
} from '../../types/freightOrder';
import FreightOrderStatusTag from '../../components/FreightOrderStatusTag';
import { zhCN } from '../../locale/zh-CN';

const { TextArea } = Input;

/** 原因最少 5 个字 —— 与后端 `OrderConstants.REASON_MIN_LENGTH` 一致。 */
const REASON_MIN = 5;
/**
 * 原因最多 255 个字 —— 与后端 `OrderConstants.REASON_MAX_LENGTH` 一致
 * (V42 的 cancel_reason / close_reason / void_reason 三列都是 VARCHAR(255);
 *  超长后端抛 REASON_TOO_LONG 400_107)。
 *
 * <p>**上限由输入框的 `maxLength` 兜住** —— 取消原因那个 `TextArea` 带了
 * `maxLength={REASON_MAX}`, 用户根本输不进第 256 个字, 所以这里**不再**写
 * 一条永远不可达的长度校验分支 (写了也是死代码, 反而会让人以为上限没生效)。
 */
const REASON_MAX = 255;

const FreightOrderDetailPage: React.FC = () => {
  const { id } = useParams<{ id: string }>();
  const orderId = Number(id);
  const navigate = useNavigate();
  const [detail, setDetail] = useState<FreightOrderDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [acting, setActing] = useState(false);

  const load = async () => {
    setLoading(true);
    try {
      setDetail(await portalFreightOrderService.detail(orderId));
    } catch {
      message.error('委托单加载失败');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, [orderId]);

  const onConfirm = async () => {
    setActing(true);
    try {
      await portalFreightOrderService.confirm(orderId);
      message.success('委托单已确认');
      await load();
    } catch {
      // http.ts 不弹通知, 这里给一条兜底提示。
      message.error('确认失败, 请稍后重试');
    } finally {
      setActing(false);
    }
  };

  const onCancel = async () => {
    if (reason.trim().length < REASON_MIN) {
      message.error(`取消原因至少 ${REASON_MIN} 个字`);
      return;
    }
    setActing(true);
    try {
      await portalFreightOrderService.cancel(orderId, reason.trim());
      message.success('委托单已取消');
      setCancelOpen(false);
      setReason('');
      await load();
    } catch {
      message.error('取消失败, 请稍后重试');
    } finally {
      setActing(false);
    }
  };

  if (loading) {
    return <Spin />;
  }
  if (!detail) {
    return <Card>委托单不存在</Card>;
  }

  const canConfirm = detail.allowedNextStates.includes('CONFIRMED');
  const canCancel = detail.allowedNextStates.includes('CANCELLED');
  // 4.7 / 4.8 — 「能不能编辑」由后端算好的 `editable` 决定 (门户端是「DRAFT **且
  // 门户自建**」为 true), 前端**不自己判状态**; 字段缺省 (老后端) 时按「不可编辑」处理。
  const canEdit = detail.editable === true;
  // 4.8 — 「这张单是我方代建的」提示。
  // 客户自助编辑会把我方填的供应商与成本额永久抹掉 (后端明细是「删旧行 + 插新行」,
  // 客户送不回成本字段) ⇒ 这类单 editable=false, 前端要告诉客户为什么改不了、该找谁。
  // ⚠️ 「能不能编辑」只由 detail.editable 决定 —— 前端**不自己判状态、也不拿来源去判
  // 能不能编辑**; createdChannel 只用来区分「不可编辑」的**原因**。
  // 来源字面量与后端 `OrderConstants.CHANNEL_ADMIN` / `CHANNEL_PORTAL` 一致 (防漂移)。
  const adminCreated = detail.editable === false && detail.createdChannel === 'ADMIN';

  return (
    <Card
      title={
        <span>
          {detail.orderNo} <FreightOrderStatusTag status={detail.orderStatus} />
        </span>
      }
      extra={
        <span>
          {canConfirm && (
            <Button type="primary" loading={acting} onClick={onConfirm}>
              {zhCN.freightOrder.confirm}
            </Button>
          )}
          {canCancel && (
            <Button
              danger
              style={{ marginLeft: 8 }}
              onClick={() => setCancelOpen(true)}
            >
              {zhCN.freightOrder.cancel}
            </Button>
          )}
          {canEdit ? (
            <Button
              style={{ marginLeft: 8 }}
              onClick={() => navigate(`/freight-orders/${orderId}/edit`)}
            >
              {zhCN.freightOrder.edit}
            </Button>
          ) : null}
          {/* 4.26 — 只读深链：委托单 id 即段/任务后端 byOrder 的 orderId。
              两个入口与状态机无关，CANCELLED 单也能点进去看关联段/任务。 */}
          <Button
            style={{ marginLeft: 8 }}
            onClick={() => navigate(`/segments?orderId=${orderId}`)}
          >
            {zhCN.freightOrder.viewSegments}
          </Button>
          <Button
            style={{ marginLeft: 8 }}
            onClick={() => navigate(`/handling?orderId=${orderId}`)}
          >
            {zhCN.freightOrder.viewHandlingTasks}
          </Button>
          <Button style={{ marginLeft: 8 }} onClick={() => navigate('/freight-orders')}>
            {zhCN.freightOrder.backToList}
          </Button>
        </span>
      }
    >
      {adminCreated ? (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          message={zhCN.freightOrder.adminCreatedHint}
        />
      ) : null}

      <Descriptions bordered column={2} size="small">
        <Descriptions.Item label={zhCN.freightOrder.column.businessType}>
          {detail.businessType ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.tradeDirection}>
          {detail.tradeDirection ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.incoterms}>
          {detail.incoterms ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.serviceType}>
          {detail.serviceType ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.origin}>
          {detail.originAddress ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.destination}>
          {detail.destAddress ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.etd}>
          {detail.etd ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.eta}>
          {detail.eta ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.weight}>
          {detail.totalWeightKg ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.volume}>
          {detail.totalVolumeCbm ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.container}>
          {detail.containerQty ?? '—'} {detail.containerTypeCode ?? ''}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.currency}>
          {detail.settlementCurrency ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.marks} span={2}>
          {detail.marksAndNos ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label={zhCN.freightOrder.column.description} span={2}>
          {detail.cargoDescription ?? '—'}
        </Descriptions.Item>
      </Descriptions>

      <Card size="small" title={zhCN.freightOrder.cargoTitle} style={{ marginTop: 16 }}>
        <Table<FreightOrderCargo>
          rowKey="id"
          size="small"
          pagination={false}
          dataSource={detail.cargo}
          columns={[
            { title: '品名', dataIndex: 'cargoNameCn' },
            { title: 'HS 编码', dataIndex: 'hsCode' },
            { title: '件数', dataIndex: 'pkgQty' },
            { title: '重量 (kg)', dataIndex: 'weightKg' },
            { title: '体积 (m³)', dataIndex: 'volumeCbm' },
            {
              // 4.7 Task 7 —— 危险品申报。
              //
              // `isDangerous` 是响应侧的 Integer (0/1), **只认 1** —— 与
              // `FreightOrderForm.tsx` 的 `toBool` (只认 0/1, 非法值交 null)、
              // 管理端 `lumen-admin-web/src/pages/Order/Detail.tsx` 的
              // `v === 1 ? '是' : '否'` 同源。别写「非 0 即是危险品」——
              // 非法值 (例如 2) 不该被猜成「是」。
              //
              // `unNo` **原样展示库里存的值**, 不补 `UN ` 前缀 —— 门户的这个
              // Input **不校验格式**, 后端也只管长度 (`CargoRequest.unNo` 只有
              // `@Size(max = 16)`), 客户完全可以不带前缀 (填 '3480' 也照样提交),
              // 所以库里就可能是 '3480'。**这里不猜** —— 猜错了就是把客户填的值
              // 改掉; 补前缀还会渲染成 `UN UN3480`。
              // (表单 placeholder 写的是 'UN1234', 那只是**示例**, 不是约定。)
              title: zhCN.freightOrder.cargo.isDangerous,
              render: (_: unknown, cargo: FreightOrderCargo) =>
                cargo.isDangerous === 1
                  ? [cargo.unNo, cargo.dangerClass].filter(Boolean).join(' · ') ||
                    zhCN.freightOrder.cargo.declared
                  : '-',
            },
          ]}
        />
      </Card>

      <Card size="small" title={zhCN.freightOrder.serviceTitle} style={{ marginTop: 16 }}>
        <Table<FreightOrderServiceItem>
          rowKey="id"
          size="small"
          pagination={false}
          dataSource={detail.serviceItems}
          columns={[
            { title: zhCN.freightOrder.column.feeType, dataIndex: 'feeType' },
            { title: zhCN.freightOrder.column.feeName, dataIndex: 'feeName' },
            { title: zhCN.freightOrder.column.calcBasis, dataIndex: 'calcBasis' },
            { title: '数量', dataIndex: 'qty' },
            { title: '单价', dataIndex: 'unitPrice' },
            { title: '金额', dataIndex: 'amount' },
            { title: '币种', dataIndex: 'currencyCode' },
          ]}
        />
      </Card>

      <Modal
        open={cancelOpen}
        title={zhCN.freightOrder.cancelTitle}
        onCancel={() => setCancelOpen(false)}
        onOk={onCancel}
        confirmLoading={acting}
        okText="确认"
        cancelText="再想想"
      >
        <TextArea
          rows={4}
          value={reason}
          maxLength={REASON_MAX}
          onChange={(e) => setReason(e.target.value)}
          placeholder={zhCN.freightOrder.cancelReasonPlaceholder}
        />
      </Modal>
    </Card>
  );
};

export default FreightOrderDetailPage;
