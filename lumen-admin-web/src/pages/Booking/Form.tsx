/**
 * Lumen Admin — 订舱建单页（Iteration 4.58）.
 *
 * <p>入口：
 *   - `Booking/List` 工具栏「新建订舱」（`booking:create`）→ `/booking/bookings/new`；
 *   - `Order/Detail`「创建订舱」（`booking:create` 且委托单状态 CONFIRMED / IN_OPERATION）
 *     → `/booking/bookings/new?orderId=<id>`。
 *
 * <p><b>只做新建</b>：订舱建单后字段变更走 `amend`（变更）动作，后端没有编辑端点。
 *
 * <p><b>委托单带入</b>：选中委托单（或 URL 带 `orderId`）后调 `orderService.get`，把
 * ETD/ETA（仅当表单为空时）与箱货首行（箱型/数量/重量/体积/唛头/货物描述/危险品/UN 号）
 * 带入表单，用户可继续调整。可建单状态与后端 `BookingServiceImpl.BOOKABLE_ORDER_STATES`
 * 一致：CONFIRMED / IN_OPERATION；最终校验仍以后端 `ORDER_NOT_CONFIRMED(25004)` 为准。
 *
 * <p><b>日期时间格式</b>：`etd/eta` → `YYYY-MM-DD`；截关时间 → `YYYY-MM-DDTHH:mm:ss`
 * （与后端 `LocalDateTime` 的 Jackson 默认格式一致）。
 */

import {
  App as AntApp,
  Alert,
  Button,
  Card,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Select,
  Space,
  Spin,
  Switch,
} from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import {
  BOOKING_CHANNEL_OPTIONS,
  bookingService,
  type CreateBookingCargoPayload,
  type CreateBookingPayload,
} from '@/services/booking/booking';
import { orderService } from '@/services/order/orderService';
import type { OrderDetail, OrderRow } from '@/services/order/orderService';

const { TextArea } = Input;

const ORDER_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_CONFIRM: '待确认',
  CONFIRMED: '已确认',
  IN_OPERATION: '操作中',
  DELIVERED: '已交付',
  SETTLED: '已结算',
  CLOSED: '已归档',
  CANCELLED: '已取消',
  VOID: '已作废',
};

const BOOKABLE_ORDER_STATUSES = ['CONFIRMED', 'IN_OPERATION'];

interface OrderOption {
  value: number;
  label: string;
}

interface CargoFormRow {
  containerNo?: string;
  sealNo?: string;
  containerTypeCode?: string;
  qty?: number;
  weightKg?: number;
  volumeCbm?: number;
  marks?: string;
  cargoDesc?: string;
  isDangerous?: boolean;
  unNo?: string;
  dgrNo?: string;
}

interface FormValues {
  orderId?: number;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  originPort?: string;
  destPort?: string;
  etd?: Dayjs;
  eta?: Dayjs;
  cutOffAt?: Dayjs;
  vgmCutOffAt?: Dayjs;
  siCutOffAt?: Dayjs;
  customsCutOffAt?: Dayjs;
  dgrCutOffAt?: Dayjs;
  bookingChannel?: string;
  contractNo?: string;
  requestId?: string;
  remark?: string;
  cargo?: CargoFormRow[];
}

function orderOption(row: Pick<OrderRow, 'id' | 'orderNo' | 'orderStatus'>): OrderOption {
  const status = ORDER_STATUS_LABEL[row.orderStatus] ?? row.orderStatus;
  return { value: row.id, label: `${row.orderNo}（${status}）` };
}

function mergeOptions(prev: OrderOption[], added: OrderOption[]): OrderOption[] {
  const map = new Map<number, OrderOption>();
  for (const item of prev) map.set(item.value, item);
  for (const item of added) map.set(item.value, item);
  return Array.from(map.values());
}

function cargoFromOrder(d: OrderDetail): CargoFormRow {
  const dangerous = d.isDangerous === 1;
  const unNo = (d.cargo ?? []).map((c) => c.unNo).find((v) => v != null && String(v).trim() !== '');
  return {
    containerTypeCode: d.containerTypeCode ?? undefined,
    qty: d.containerQty ?? 1,
    weightKg: d.totalWeightKg ?? undefined,
    volumeCbm: d.totalVolumeCbm ?? undefined,
    marks: d.marksAndNos ?? undefined,
    cargoDesc: d.cargoDescription ?? undefined,
    isDangerous: dangerous,
    unNo: dangerous && unNo != null ? String(unNo) : undefined,
  };
}

function formatDate(d: Dayjs | undefined): string | undefined {
  return d ? d.format('YYYY-MM-DD') : undefined;
}

function formatDateTime(d: Dayjs | undefined): string | undefined {
  return d ? d.format('YYYY-MM-DDTHH:mm:ss') : undefined;
}

export default function BookingFormPage() {
  const nav = useNavigate();
  const access = useAccess();
  const { message } = AntApp.useApp();
  const [searchParams] = useSearchParams();
  const [form] = Form.useForm<FormValues>();

  const canViewOrder = access.canRead('order:view');
  const [orderOptions, setOrderOptions] = useState<OrderOption[]>([]);
  const [orderLoading, setOrderLoading] = useState(false);
  const [prefilling, setPrefilling] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const pickOrder = async (orderId: number) => {
    setPrefilling(true);
    try {
      const d = await orderService.get(orderId);
      setOrderOptions((prev) => mergeOptions(prev, [orderOption(d)]));
      const current = form.getFieldsValue(['etd', 'eta']);
      form.setFieldsValue({
        orderId: d.id,
        etd: current.etd ?? (d.etd ? dayjs(d.etd) : undefined),
        eta: current.eta ?? (d.eta ? dayjs(d.eta) : undefined),
        cargo: [cargoFromOrder(d)],
      });
      message.info('已按委托单带入订舱信息，可继续调整');
    } catch {
      /* 拦截器已提示 */
    } finally {
      setPrefilling(false);
    }
  };

  useEffect(() => {
    if (!canViewOrder) return;
    let cancelled = false;
    void (async () => {
      setOrderLoading(true);
      try {
        const pages = await Promise.all(
          BOOKABLE_ORDER_STATUSES.map((status) =>
            orderService.page({ current: 1, size: 50, status }),
          ),
        );
        if (cancelled) return;
        const merged = pages.flatMap((p) => (p.records ?? []).map(orderOption));
        setOrderOptions((prev) => mergeOptions(prev, merged));
      } catch {
        /* 拦截器已提示；仍可尝试按单号搜索 */
      } finally {
        if (!cancelled) setOrderLoading(false);
      }
      const raw = searchParams.get('orderId');
      const orderId = raw ? Number(raw) : NaN;
      if (!cancelled && Number.isFinite(orderId) && orderId > 0) {
        await pickOrder(orderId);
      }
    })();
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [canViewOrder]);

  const searchOrders = async (keyword: string) => {
    if (!canViewOrder) return;
    setOrderLoading(true);
    try {
      const page = await orderService.page({
        current: 1,
        size: 20,
        orderNo: keyword.trim() ? keyword.trim() : undefined,
      });
      setOrderOptions((prev) => mergeOptions(prev, (page.records ?? []).map(orderOption)));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setOrderLoading(false);
    }
  };

  const onFinish = async (values: FormValues) => {
    const payload: CreateBookingPayload = {
      orderId: values.orderId as number,
      carrierId: values.carrierId ?? undefined,
      vesselName: values.vesselName?.trim() || undefined,
      voyageNo: values.voyageNo?.trim() || undefined,
      originPort: values.originPort?.trim() || undefined,
      destPort: values.destPort?.trim() || undefined,
      etd: formatDate(values.etd),
      eta: formatDate(values.eta),
      cutOffAt: formatDateTime(values.cutOffAt),
      vgmCutOffAt: formatDateTime(values.vgmCutOffAt),
      siCutOffAt: formatDateTime(values.siCutOffAt),
      customsCutOffAt: formatDateTime(values.customsCutOffAt),
      dgrCutOffAt: formatDateTime(values.dgrCutOffAt),
      bookingChannel: values.bookingChannel ?? 'EMAIL',
      contractNo: values.contractNo?.trim() || undefined,
      requestId: values.requestId?.trim() || undefined,
      remark: values.remark?.trim() || undefined,
      cargo: (values.cargo ?? []).map((row): CreateBookingCargoPayload => ({
        containerNo: row.containerNo?.trim() || undefined,
        sealNo: row.sealNo?.trim() || undefined,
        containerTypeCode: row.containerTypeCode?.trim() || undefined,
        qty: row.qty ?? undefined,
        weightKg: row.weightKg ?? undefined,
        volumeCbm: row.volumeCbm ?? undefined,
        marks: row.marks?.trim() || undefined,
        cargoDesc: row.cargoDesc?.trim() || undefined,
        isDangerous: Boolean(row.isDangerous),
        unNo: row.unNo?.trim() || undefined,
        dgrNo: row.dgrNo?.trim() || undefined,
      })),
    };
    setSubmitting(true);
    try {
      const created = await bookingService.create(payload);
      message.success('订舱单已创建');
      nav(`/booking/bookings/${created.id}`);
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSubmitting(false);
    }
  };

  if (!canViewOrder) {
    return (
      <Card title="新建订舱">
        <Alert
          type="warning"
          showIcon
          message="缺少 order:view 权限，无法选择委托单"
          description="新建订舱需要先能查看委托单（order:view）。请联系管理员补充权限后再试。"
        />
      </Card>
    );
  }

  return (
    <Card title="新建订舱">
      <Form<FormValues>
        form={form}
        layout="vertical"
        initialValues={{ bookingChannel: 'EMAIL' }}
        onFinish={(values) => void onFinish(values)}
      >
        <Form.Item
          name="orderId"
          label="委托单"
          rules={[{ required: true, message: '请选择委托单' }]}
          extra="仅可订舱状态（已确认 / 操作中）的委托单可建单；选中后自动带入 ETD/ETA 与箱货首行"
        >
          <Select
            showSearch
            allowClear
            filterOption={false}
            style={{ maxWidth: 520 }}
            placeholder="按委托单号搜索或选择"
            loading={orderLoading || prefilling}
            options={orderOptions}
            notFoundContent={orderLoading ? <Spin size="small" /> : undefined}
            onSearch={(kw) => void searchOrders(kw)}
            onChange={(value) => {
              if (value != null) void pickOrder(Number(value));
            }}
          />
        </Form.Item>

        <Space wrap align="start" size="middle">
          <Form.Item name="carrierId" label="承运人 ID">
            <InputNumber min={1} placeholder="承运人 ID" style={{ width: 160 }} />
          </Form.Item>
          <Form.Item name="vesselName" label="船名">
            <Input maxLength={128} style={{ width: 200 }} />
          </Form.Item>
          <Form.Item name="voyageNo" label="航次">
            <Input maxLength={32} style={{ width: 140 }} />
          </Form.Item>
          <Form.Item name="originPort" label="起运港">
            <Input maxLength={64} placeholder="如 CNSHA" style={{ width: 160 }} />
          </Form.Item>
          <Form.Item name="destPort" label="目的港">
            <Input maxLength={64} placeholder="如 USLAX" style={{ width: 160 }} />
          </Form.Item>
        </Space>

        <Space wrap align="start" size="middle">
          <Form.Item name="etd" label="ETD">
            <DatePicker />
          </Form.Item>
          <Form.Item name="eta" label="ETA">
            <DatePicker />
          </Form.Item>
          <Form.Item name="bookingChannel" label="订舱渠道" rules={[{ required: true }]}>
            <Select
              style={{ width: 140 }}
              options={[...BOOKING_CHANNEL_OPTIONS]}
            />
          </Form.Item>
          <Form.Item name="contractNo" label="合约号">
            <Input maxLength={64} style={{ width: 180 }} />
          </Form.Item>
        </Space>

        <Space wrap align="start" size="middle">
          <Form.Item name="cutOffAt" label="截关时间">
            <DatePicker showTime format="YYYY-MM-DD HH:mm:ss" />
          </Form.Item>
          <Form.Item name="vgmCutOffAt" label="VGM 截关">
            <DatePicker showTime format="YYYY-MM-DD HH:mm:ss" />
          </Form.Item>
          <Form.Item name="siCutOffAt" label="SI 截关">
            <DatePicker showTime format="YYYY-MM-DD HH:mm:ss" />
          </Form.Item>
          <Form.Item name="customsCutOffAt" label="报关截关">
            <DatePicker showTime format="YYYY-MM-DD HH:mm:ss" />
          </Form.Item>
          <Form.Item name="dgrCutOffAt" label="危申报截关">
            <DatePicker showTime format="YYYY-MM-DD HH:mm:ss" />
          </Form.Item>
        </Space>

        <Space wrap align="start" size="middle">
          <Form.Item
            name="requestId"
            label="请求幂等键"
            extra="留空由后端生成；同一幂等键重复提交返回 25013"
          >
            <Input maxLength={64} placeholder="留空自动生成" style={{ width: 260 }} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <TextArea rows={2} maxLength={500} style={{ width: 420 }} />
          </Form.Item>
        </Space>

        <Form.List
          name="cargo"
          rules={[
            {
              validator: async (_, value) => {
                if (!value || value.length === 0) {
                  throw new Error('请至少添加一行箱货明细');
                }
              },
            },
          ]}
        >
          {(fields, { add, remove }, meta) => (
            <Card size="small" title="箱货明细" style={{ marginBottom: 16 }}>
              {fields.map(({ key, name, ...restField }) => (
                <Space key={key} wrap align="start">
                  <Form.Item {...restField} name={[name, 'containerNo']}>
                    <Input placeholder="箱号" maxLength={16} style={{ width: 130 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'sealNo']}>
                    <Input placeholder="封号" maxLength={16} style={{ width: 110 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'containerTypeCode']}>
                    <Input placeholder="箱型" maxLength={16} style={{ width: 90 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'qty']}>
                    <InputNumber placeholder="数量" min={0} style={{ width: 90 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'weightKg']}>
                    <InputNumber placeholder="重量 KG" min={0} style={{ width: 110 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'volumeCbm']}>
                    <InputNumber placeholder="体积 CBM" min={0} style={{ width: 110 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'marks']}>
                    <Input placeholder="唛头" maxLength={500} style={{ width: 120 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'cargoDesc']}>
                    <Input placeholder="货物描述" maxLength={500} style={{ width: 160 }} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'isDangerous']} valuePropName="checked">
                    <Switch checkedChildren="危" unCheckedChildren="普" />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'unNo']}
                    rules={[
                      {
                        validator: async (_, value) => {
                          const dangerous = form.getFieldValue(['cargo', name, 'isDangerous']);
                          if (dangerous && !String(value ?? '').trim()) {
                            throw new Error('危险品须填写 UN 号');
                          }
                        },
                      },
                    ]}
                  >
                    <Input placeholder="UN No" maxLength={16} style={{ width: 100 }} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'dgrNo']}
                    rules={[
                      {
                        validator: async (_, value) => {
                          const dangerous = form.getFieldValue(['cargo', name, 'isDangerous']);
                          if (dangerous && !String(value ?? '').trim()) {
                            throw new Error('危险品须填写 DGR 号');
                          }
                        },
                      },
                    ]}
                  >
                    <Input placeholder="DGR 号" maxLength={32} style={{ width: 110 }} />
                  </Form.Item>
                  <Button danger onClick={() => remove(name)}>
                    删除
                  </Button>
                </Space>
              ))}
              <Button
                onClick={() => add({ isDangerous: false, qty: 1 })}
                disabled={prefilling}
              >
                添加箱货明细
              </Button>
              {meta.errors.length > 0 && (
                <div style={{ color: '#ff4d4f', marginTop: 8 }}>{meta.errors}</div>
              )}
            </Card>
          )}
        </Form.List>

        <Space>
          <Button type="primary" htmlType="submit" loading={submitting || prefilling}>
            创建订舱
          </Button>
          <Button onClick={() => nav('/booking/bookings')}>返回列表</Button>
        </Space>
      </Form>
    </Card>
  );
}
