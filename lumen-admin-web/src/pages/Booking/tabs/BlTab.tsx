/**
 * 订舱详情 — 提单 BL 页签 (Iteration 4.59).
 *
 * 列表：`GET /bookings/{bookingId}/bls`（`bl:view`）。
 * 新建：`POST /bookings/{bookingId}/bl`（`bl:create` 且订舱状态 ∈ {BOOKED, CONFIRMED, ALLOCATED}）。
 * 行内动作按 V48 BL 状态机 + 权限（前端只做可见性，合法性由后端状态机判定）：
 *   DRAFT           → 提交（bl:submit）
 *   PENDING_CONFIRM → 确认（bl:confirm）/ 驳回（bl:return，理由）
 *   CONFIRMED       → 改单（bl:amend，理由 + 费用）/ 签发（bl:issue，日期）/ 作废（bl:void，理由）
 *   ISSUED          → 放单（bl:release，交付对象）/ 电放（bl:telex-release，授权人可空）/ 作废
 *   AMENDED         → 作废
 */

import { App, Button, Form, Input, InputNumber, Modal, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { BL_STATUS_LABEL, blService } from '@/services/booking/document';
import type { BlView, CreateBlCargoPayload, CreateBlPayload } from '@/services/booking/document';

interface Props {
  bookingId: number;
  bookingStatus: string;
}

const BL_TYPE_OPTIONS = [
  { value: 'ORIGINAL', label: '正本' },
  { value: 'TELEX', label: '电放' },
  { value: 'SWB', label: '海运单' },
];

const FREIGHT_TERM_OPTIONS = [
  { value: 'PREPAID', label: '预付' },
  { value: 'COLLECT', label: '到付' },
];

const CREATABLE_BOOKING_STATUSES = ['BOOKED', 'CONFIRMED', 'ALLOCATED'];
const VOIDABLE = ['DRAFT', 'PENDING_CONFIRM', 'CONFIRMED', 'ISSUED', 'AMENDED'];

type ActionKind = 'RETURN' | 'AMEND' | 'ISSUE' | 'RELEASE' | 'TELEX' | 'VOID';

const ACTION_META: Record<ActionKind, { title: string; label: string; ok: string }> = {
  RETURN: { title: '驳回提单', label: '驳回原因', ok: '已驳回' },
  AMEND: { title: '提单改单', label: '改单原因', ok: '已提交改单' },
  ISSUE: { title: '签发提单', label: '签发日期（YYYY-MM-DD）', ok: '已签发' },
  RELEASE: { title: '放单', label: '交付对象', ok: '已放单' },
  TELEX: { title: '电放', label: '授权人 ID（可空）', ok: '已电放' },
  VOID: { title: '作废提单', label: '作废原因', ok: '已作废' },
};

interface BlFormValues {
  blType?: string;
  releaseType?: string;
  freightTerm?: string;
  originalCopies?: number;
  marksAndNos?: string;
  cargoDesc?: string;
  totalPkgs?: number;
  totalWeight?: number;
  totalVolume?: number;
  cargo?: CreateBlCargoPayload[];
}

interface ActionFormValues {
  reason?: string;
  fee?: number;
  issueDate?: string;
  releasedTo?: string;
  authorizedBy?: string;
}

export default function BlTab({ bookingId, bookingStatus }: Props) {
  const access = useAccess();
  const { message } = App.useApp();

  const [rows, setRows] = useState<BlView[]>([]);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [action, setAction] = useState<{ kind: ActionKind; row: BlView } | null>(null);
  const [createForm] = Form.useForm<BlFormValues>();
  const [actionForm] = Form.useForm<ActionFormValues>();

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setRows(await blService.listByBooking(bookingId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [bookingId]);

  useEffect(() => {
    void load();
  }, [load]);

  const doCreate = async (values: BlFormValues) => {
    const payload: CreateBlPayload = {
      blType: values.blType ?? 'ORIGINAL',
      releaseType: values.releaseType,
      freightTerm: values.freightTerm,
      originalCopies: values.originalCopies,
      marksAndNos: values.marksAndNos,
      cargoDesc: values.cargoDesc,
      totalPkgs: values.totalPkgs,
      totalWeight: values.totalWeight,
      totalVolume: values.totalVolume,
      cargo: (values.cargo ?? []).map((c) => ({
        marks: c?.marks,
        cargoDesc: c?.cargoDesc,
        pkgs: c?.pkgs,
        pkgType: c?.pkgType,
        weightKg: c?.weightKg,
        volumeCbm: c?.volumeCbm,
        hsCode: c?.hsCode,
        cargoValue: c?.cargoValue,
        currencyCode: c?.currencyCode,
      })),
    };
    setBusy(true);
    try {
      await blService.create(bookingId, payload);
      message.success('提单草稿已创建');
      setCreateOpen(false);
      createForm.resetFields();
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const doAction = async (values: ActionFormValues) => {
    if (!action) return;
    const { kind, row } = action;
    const reason = values.reason != null ? String(values.reason) : '';
    setBusy(true);
    try {
      if (kind === 'RETURN') await blService.returnDraft(row.id, reason);
      else if (kind === 'AMEND')
        await blService.amend(row.id, reason, values.fee != null ? Number(values.fee) : undefined);
      else if (kind === 'ISSUE') await blService.issue(row.id, String(values.issueDate ?? ''));
      else if (kind === 'RELEASE') await blService.release(row.id, String(values.releasedTo ?? ''));
      else if (kind === 'TELEX')
        await blService.telexRelease(
          row.id,
          values.authorizedBy != null && String(values.authorizedBy).trim() !== ''
            ? Number(values.authorizedBy)
            : undefined,
        );
      else if (kind === 'VOID') await blService.voidBl(row.id, reason);
      message.success(ACTION_META[kind].ok);
      setAction(null);
      actionForm.resetFields();
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const quickAction = async (row: BlView, kind: 'SUBMIT' | 'CONFIRM') => {
    setBusy(true);
    try {
      if (kind === 'SUBMIT') {
        await blService.submit(row.id);
        message.success('已提交客户复核');
      } else {
        await blService.confirm(row.id);
        message.success('提单已确认');
      }
      await load();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false);
    }
  };

  const renderActions = (row: BlView) => {
    const s = row.blStatus;
    const btns: React.ReactNode[] = [];
    if (s === 'DRAFT' && access.canRead('bl:submit')) {
      btns.push(
        <Button key="submit" type="link" size="small" onClick={() => void quickAction(row, 'SUBMIT')}>
          提交复核
        </Button>,
      );
    }
    if (s === 'PENDING_CONFIRM' && access.canRead('bl:confirm')) {
      btns.push(
        <Button key="confirm" type="link" size="small" onClick={() => void quickAction(row, 'CONFIRM')}>
          确认提单
        </Button>,
      );
    }
    if (s === 'PENDING_CONFIRM' && access.canRead('bl:return')) {
      btns.push(
        <Button key="return" type="link" size="small" onClick={() => setAction({ kind: 'RETURN', row })}>
          驳回提单
        </Button>,
      );
    }
    if (s === 'CONFIRMED' && access.canRead('bl:amend')) {
      btns.push(
        <Button key="amend" type="link" size="small" onClick={() => setAction({ kind: 'AMEND', row })}>
          改单
        </Button>,
      );
    }
    if (s === 'CONFIRMED' && access.canRead('bl:issue')) {
      btns.push(
        <Button key="issue" type="link" size="small" onClick={() => setAction({ kind: 'ISSUE', row })}>
          签发提单
        </Button>,
      );
    }
    if (s === 'ISSUED' && access.canRead('bl:release')) {
      btns.push(
        <Button key="release" type="link" size="small" onClick={() => setAction({ kind: 'RELEASE', row })}>
          放单
        </Button>,
      );
    }
    if (s === 'ISSUED' && access.canRead('bl:telex-release')) {
      btns.push(
        <Button key="telex" type="link" size="small" onClick={() => setAction({ kind: 'TELEX', row })}>
          电放
        </Button>,
      );
    }
    if (VOIDABLE.includes(s) && access.canRead('bl:void')) {
      btns.push(
        <Button key="void" type="link" size="small" danger onClick={() => setAction({ kind: 'VOID', row })}>
          作废提单
        </Button>,
      );
    }
    return btns.length ? (
      <Space size={0} wrap>
        {btns}
      </Space>
    ) : (
      '—'
    );
  };

  const columns: ColumnsType<BlView> = [
    { title: '提单号', dataIndex: 'blNo', width: 170 },
    {
      title: '类型',
      dataIndex: 'blType',
      width: 90,
      render: (v) => BL_TYPE_OPTIONS.find((o) => o.value === v)?.label ?? v ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'blStatus',
      width: 110,
      render: (v: string) => {
        const meta = BL_STATUS_LABEL[v] ?? { text: v, color: 'default' };
        return <Tag color={meta.color}>{meta.text}</Tag>;
      },
    },
    { title: '放单类型', dataIndex: 'releaseType', width: 100, render: (v) => v ?? '—' },
    { title: '贸易条款', dataIndex: 'freightTerm', width: 100, render: (v) => v ?? '—' },
    { title: '正本份数', dataIndex: 'originalCopies', width: 90, render: (v) => v ?? '—' },
    { title: '签发日期', dataIndex: 'issueDate', width: 120, render: (v) => v ?? '—' },
    {
      title: '操作',
      key: 'actions',
      width: 240,
      render: (_, row) => renderActions(row),
    },
  ];

  const canCreate =
    access.canRead('bl:create') && CREATABLE_BOOKING_STATUSES.includes(bookingStatus);
  const meta = action ? ACTION_META[action.kind] : null;

  return (
    <div>
      <div style={{ marginBottom: 12, display: 'flex', justifyContent: 'space-between' }}>
        <span style={{ color: 'rgba(0,0,0,0.45)', fontSize: 13 }}>
          共 {rows.length} 张提单（提单需先有已确认的补料 SI 才能提交复核）
        </span>
        {canCreate && (
          <Button type="primary" onClick={() => setCreateOpen(true)}>
            新建提单
          </Button>
        )}
      </div>

      <Table<BlView>
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={false}
        locale={{ emptyText: '暂无提单' }}
      />

      <Modal
        title="新建提单"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => createForm.submit()}
        confirmLoading={busy}
        destroyOnClose
        width={720}
      >
        <Form
          form={createForm}
          name="blCreate"
          layout="vertical"
          preserve={false}
          initialValues={{ blType: 'ORIGINAL' }}
          onFinish={(values) => void doCreate(values)}
        >
          <Space wrap>
            <Form.Item name="blType" label="提单类型">
              <Select style={{ width: 140 }} options={BL_TYPE_OPTIONS} />
            </Form.Item>
            <Form.Item name="releaseType" label="放单类型">
              <Select style={{ width: 140 }} allowClear options={BL_TYPE_OPTIONS} />
            </Form.Item>
            <Form.Item name="freightTerm" label="贸易条款">
              <Select style={{ width: 140 }} allowClear options={FREIGHT_TERM_OPTIONS} />
            </Form.Item>
            <Form.Item name="originalCopies" label="正本份数">
              <InputNumber min={0} style={{ width: 100 }} />
            </Form.Item>
          </Space>
          <Space wrap>
            <Form.Item name="totalPkgs" label="总件数">
              <InputNumber min={0} style={{ width: 120 }} />
            </Form.Item>
            <Form.Item name="totalWeight" label="总重量(KG)">
              <InputNumber min={0} style={{ width: 140 }} />
            </Form.Item>
            <Form.Item name="totalVolume" label="总体积(CBM)">
              <InputNumber min={0} style={{ width: 140 }} />
            </Form.Item>
          </Space>
          <Form.Item name="marksAndNos" label="唛头">
            <Input />
          </Form.Item>
          <Form.Item name="cargoDesc" label="货物描述">
            <Input.TextArea rows={2} />
          </Form.Item>

          <Form.List name="cargo">
            {(fields, { add, remove }) => (
              <div>
                <div style={{ marginBottom: 8 }}>
                  <span style={{ marginRight: 8 }}>货物明细（可留空）</span>
                  <Button size="small" onClick={() => add({})}>
                    添加货物行
                  </Button>
                </div>
                {fields.map((field) => (
                  <Space key={field.key} wrap style={{ marginBottom: 8 }}>
                    <Form.Item name={[field.name, 'marks']} label="唛头" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'cargoDesc']} label="货描" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 140 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'pkgs']} label="件数" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 90 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'pkgType']} label="包装" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 90 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'weightKg']} label="重量(KG)" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'volumeCbm']} label="体积(CBM)" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'hsCode']} label="HS 编码" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'cargoValue']} label="货值" style={{ marginBottom: 0 }}>
                      <InputNumber min={0} style={{ width: 100 }} />
                    </Form.Item>
                    <Form.Item name={[field.name, 'currencyCode']} label="币种" style={{ marginBottom: 0 }}>
                      <Input style={{ width: 70 }} />
                    </Form.Item>
                    <Button size="small" danger onClick={() => remove(field.name)}>
                      删除
                    </Button>
                  </Space>
                ))}
              </div>
            )}
          </Form.List>
        </Form>
      </Modal>

      <Modal
        title={meta?.title ?? ''}
        open={action !== null}
        onCancel={() => setAction(null)}
        onOk={() => actionForm.submit()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form
          form={actionForm}
          name="blAction"
          layout="vertical"
          preserve={false}
          onFinish={(values) => void doAction(values)}
        >
          {(action?.kind === 'RETURN' || action?.kind === 'AMEND' || action?.kind === 'VOID') && (
            <Form.Item
              name="reason"
              label={meta?.label ?? '原因'}
              rules={[{ required: true, message: '请填写原因' }]}
            >
              <Input.TextArea rows={3} />
            </Form.Item>
          )}
          {action?.kind === 'AMEND' && (
            <Form.Item name="fee" label="改单费用（可空）">
              <InputNumber min={0} style={{ width: 160 }} />
            </Form.Item>
          )}
          {action?.kind === 'ISSUE' && (
            <Form.Item
              name="issueDate"
              label={meta?.label ?? '签发日期'}
              rules={[
                { required: true, message: '请填写签发日期' },
                { pattern: /^\d{4}-\d{2}-\d{2}$/, message: '格式 YYYY-MM-DD' },
              ]}
            >
              <Input placeholder="2026-12-31" />
            </Form.Item>
          )}
          {action?.kind === 'RELEASE' && (
            <Form.Item
              name="releasedTo"
              label={meta?.label ?? '交付对象'}
              rules={[{ required: true, message: '请填写交付对象' }]}
            >
              <Input />
            </Form.Item>
          )}
          {action?.kind === 'TELEX' && (
            <Form.Item name="authorizedBy" label={meta?.label ?? '授权人 ID'}>
              <Input placeholder="可空" />
            </Form.Item>
          )}
        </Form>
      </Modal>
    </div>
  );
}
