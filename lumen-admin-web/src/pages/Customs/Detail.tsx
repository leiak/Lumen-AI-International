/**
 * Lumen Admin — 报关单详情（Iteration 4.23, T5）.
 *
 * 按钮矩阵按 V50 的 CUSTOMS 状态机逐格渲染（规格 §3.3，共 14 条转移）：
 *   DRAFT           → 预提交（customs:submit）/ 退回（customs:create）/ 作废（customs:void）
 *   PENDING_DECLARE → 申报（customs:submit）/ 作废（customs:void）
 *   DECLARED        → 查验（inspect，填结果）/ 放行（release）/ 退单（reject，填原因）/ 退关（cancel，填原因）
 *   INSPECTING      → 放行（release）/ 查验异常（4.41 inspect-exception，填原因）
 *   RETURNED        → 重新编辑（4.41 redraft）
 *   RELEASED        → 结关（close）/ 退关（cancel）
 *   其余状态         → 无动作
 *
 * 4.41 补口：V50 已 seed `redraft` / `inspect_exception` 两条转移，后端补了对应端点，
 * 前端按前置态 + 权限渲染按钮（RETURNED 用 customs:create、INSPECTING 用 customs:inspect）。
 * INSPECTION_EXCEPTION 无出边，仍为终态；前端只负责按钮可见性，迁移合法性由后端状态机判定。
 */

import { App, Button, Descriptions, Form, Input, Modal, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { customsService } from '@/services/customs/customs';
import type { CustomsDeclarationView, CustomsItemView } from '@/services/customs/customs';
import {
  DECLARATION_STATUS_LABEL,
  DECLARATION_TYPE_LABEL,
  DOC_STATUS_LABEL,
  money,
} from '@/pages/Customs/List';

/** 需要填原因的五处动作；INSPECT 单独走「查验结果」弹窗。 */
type ReasonKind = 'RETURN' | 'VOID' | 'REJECT' | 'CANCEL' | 'INSPECT_EXCEPTION';

const REASON_META: Record<ReasonKind, { title: string; label: string; ok: string }> = {
  RETURN: { title: '退回修改', label: '退回原因', ok: '已退回' },
  VOID: { title: '作废报关单', label: '作废原因', ok: '已作废' },
  REJECT: { title: '海关退单', label: '退单原因', ok: '已退单' },
  CANCEL: { title: '退关', label: '退关原因', ok: '已退关' },
  INSPECT_EXCEPTION: { title: '登记查验异常', label: '异常原因', ok: '已登记查验异常' },
};

const itemColumns: ColumnsType<CustomsItemView> = [
  { title: '序号', dataIndex: 'itemNo', width: 70 },
  { title: 'HS 编码', dataIndex: 'hsCode', width: 140, render: (v) => v ?? '—' },
  { title: '货名（中文）', dataIndex: 'cargoNameCn', render: (v) => v ?? '—' },
  { title: '数量', dataIndex: 'qty', width: 100, align: 'right', render: (v) => (v ?? '—') as never },
  { title: '单位', dataIndex: 'unit', width: 80, render: (v) => v ?? '—' },
  { title: '货值', dataIndex: 'totalValue', width: 130, align: 'right', render: (v) => money(v) },
  { title: '单证号', dataIndex: 'docNo', width: 130, render: (v) => v ?? '—' },
  { title: '税费', dataIndex: 'taxAmount', width: 120, align: 'right', render: (v) => money(v) },
];

export default function CustomsDetailPage() {
  const { id } = useParams();
  const declarationId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<CustomsDeclarationView | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [reasonKind, setReasonKind] = useState<ReasonKind | null>(null);
  const [inspectOpen, setInspectOpen] = useState(false);
  const [reasonForm] = Form.useForm();
  const [inspectForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(declarationId)) return;
    setLoading(true);
    try {
      setData(await customsService.get(declarationId));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [declarationId]);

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

  const submitReason = async () => {
    if (!reasonKind) return;
    const values = await reasonForm.validateFields();
    const text = String(values.reason);
    const fn =
      reasonKind === 'RETURN'
        ? () => customsService.returnToDraft(declarationId, text)
        : reasonKind === 'VOID'
          ? () => customsService.voided(declarationId, text)
        : reasonKind === 'REJECT'
          ? () => customsService.reject(declarationId, text)
          : reasonKind === 'INSPECT_EXCEPTION'
            ? () => customsService.inspectException(declarationId, text)
            : () => customsService.cancel(declarationId, text);
    await run(fn, REASON_META[reasonKind].ok);
    setReasonKind(null);
    reasonForm.resetFields();
  };

  const submitInspect = async () => {
    const values = await inspectForm.validateFields();
    await run(
      () => customsService.inspect(declarationId, String(values.result)),
      '查验结果已登记',
    );
    setInspectOpen(false);
    inspectForm.resetFields();
  };

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.declarationStatus ?? '';
  const statusMeta = DECLARATION_STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const docMeta = DOC_STATUS_LABEL[data?.docStatus ?? ''] ?? {
    text: data?.docStatus ?? '—',
    color: 'default',
  };

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/customs/declarations')}>返回列表</Button>
        {status === 'DRAFT' && access.canRead('customs:submit') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => customsService.preSubmit(declarationId), '已提交资料')}
          >
            预提交
          </Button>
        )}
        {status === 'DRAFT' && access.canRead('customs:create') && (
          <Button onClick={() => setReasonKind('RETURN')}>退回</Button>
        )}
        {(status === 'DRAFT' || status === 'PENDING_DECLARE') && access.canRead('customs:void') && (
          <Button danger onClick={() => setReasonKind('VOID')}>
            作废
          </Button>
        )}
        {status === 'PENDING_DECLARE' && access.canRead('customs:submit') && (
          <Button
            type="primary"
            loading={busy}
            onClick={() => void run(() => customsService.submit(declarationId), '已申报')}
          >
            申报
          </Button>
        )}
        {status === 'DECLARED' && access.canRead('customs:inspect') && (
          <Button onClick={() => setInspectOpen(true)}>查验</Button>
        )}
        {status === 'INSPECTING' && access.canRead('customs:inspect') && (
          <Button danger onClick={() => setReasonKind('INSPECT_EXCEPTION')}>
            查验异常
          </Button>
        )}
        {status === 'RETURNED' && access.canRead('customs:create') && (
          <Button
            loading={busy}
            onClick={() => void run(() => customsService.redraft(declarationId), '已重新编辑')}
          >
            重新编辑
          </Button>
        )}
        {(status === 'DECLARED' || status === 'INSPECTING') &&
          access.canRead('customs:release') && (
            <Button
              type="primary"
              loading={busy}
              onClick={() => void run(() => customsService.release(declarationId), '已放行')}
            >
              放行
            </Button>
          )}
        {status === 'DECLARED' && access.canRead('customs:reject') && (
          <Button danger onClick={() => setReasonKind('REJECT')}>
            退单
          </Button>
        )}
        {(status === 'DECLARED' || status === 'RELEASED') && access.canRead('customs:cancel') && (
          <Button danger onClick={() => setReasonKind('CANCEL')}>
            退关
          </Button>
        )}
        {status === 'RELEASED' && access.canRead('customs:close') && (
          <Button
            loading={busy}
            onClick={() => void run(() => customsService.close(declarationId), '已结关')}
          >
            结关
          </Button>
        )}
      </Space>

      <Descriptions title="报关单" bordered column={3} size="small">
        <Descriptions.Item label="报关单号">{data?.declarationNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="海关编号">{data?.customsNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="类型">
          {DECLARATION_TYPE_LABEL[data?.declarationType ?? ''] ??
            (data?.declarationType ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="关联委托单">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="单证状态">
          <Tag color={docMeta.color}>{docMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="申报总价">{money(data?.totalDeclValue)}</Descriptions.Item>
        <Descriptions.Item label="税费合计">{money(data?.totalTax)}</Descriptions.Item>
        <Descriptions.Item label="申报时间">{data?.declareAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="放行时间">{data?.releaseAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注" span={2}>
          {data?.remark ?? '—'}
        </Descriptions.Item>
      </Descriptions>

      <Table<CustomsItemView>
        style={{ marginTop: 16 }}
        rowKey={(r, i) => String(r.itemNo ?? i)}
        columns={itemColumns}
        dataSource={data?.items ?? []}
        pagination={false}
        size="small"
        locale={{ emptyText: '无明细' }}
      />

      <Modal
        title={reasonKind ? REASON_META[reasonKind].title : ''}
        open={reasonKind !== null}
        onCancel={() => setReasonKind(null)}
        onOk={() => void submitReason()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={reasonForm} name="customsReasonForm" layout="vertical" preserve={false}>
          <Form.Item
            name="reason"
            label={reasonKind ? REASON_META[reasonKind].label : '原因'}
            rules={[{ required: true, message: '请填写原因' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="登记查验结果"
        open={inspectOpen}
        onCancel={() => setInspectOpen(false)}
        onOk={() => void submitInspect()}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={inspectForm} name="customsInspectForm" layout="vertical" preserve={false}>
          <Form.Item
            name="result"
            label="查验结果"
            rules={[{ required: true, message: '请填写查验结果' }]}
          >
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
