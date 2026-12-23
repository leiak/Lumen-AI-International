/**
 * Lumen Admin — Procurement quality claim workbench (Iteration 4.50).
 *
 * ProTable over `GET /api/v1/procurement/quality-claims`. Actions follow the
 * `QUALITY_CLAIM` state machine seeded by V61:
 *   DRAFT     → 提交
 *   SUBMITTED → 审批 / 驳回
 *   APPROVED  → 结算 / 驳回
 *   SETTLED / REJECTED → no actions
 *
 * 结算 calls `PayableReversalService.redFlush` on the linked paid payable,
 * so the claim amount is deducted from the supplier payable in the same
 * transaction. All actions require `purchase:quality_claim:manage`.
 */

import type { ActionType, ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App as AntApp, Button, Form, Input, Modal, Space, Tag } from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import {
  qualityClaimService,
  type QualityClaim,
} from '@/services/procurement/qualityClaim';

const STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  SUBMITTED: { text: '待审批', color: 'blue' },
  APPROVED: { text: '待结算', color: 'cyan' },
  SETTLED: { text: '已结算', color: 'green' },
  REJECTED: { text: '已驳回', color: 'red' },
};

function amountText(value: number | string | null | undefined) {
  if (value === undefined || value === null || value === '') return '—';
  const n = Number(value);
  return Number.isFinite(n) ? n.toFixed(2) : String(value);
}

/** Page wrapper at `pages/Procurement/QualityClaim/List.tsx` re-exports this. */
export default function QualityClaimList() {
  const actionRef = useRef<ActionType>();
  const { message: antMessage } = AntApp.useApp();
  const access = useAccess();
  const canManage = access.canRead('purchase:quality_claim:manage');

  const [createOpen, setCreateOpen] = useState(false);
  // 字段名带 claim_ 前缀，避免与 ProTable 查询表单的 poId/sku/status 同名 id 冲突。
  const [createForm] = Form.useForm<{
    claimPoId: string;
    claimSku: string;
    claimPenaltyRate: string;
    claimReason?: string;
  }>();
  const [rejectTarget, setRejectTarget] = useState<QualityClaim | null>(null);
  const [rejectReason, setRejectReason] = useState('');

  const run = async (id: number, action: 'submit' | 'approve' | 'settle', label: string) => {
    try {
      await qualityClaimService[action](id);
      antMessage.success(`${label}成功`);
      actionRef.current?.reload();
    } catch {
      antMessage.error(`${label}失败`);
    }
  };

  const confirmCreate = async () => {
    try {
      const values = await createForm.validateFields();
      await qualityClaimService.create({
        poId: Number(values.claimPoId),
        sku: values.claimSku.trim(),
        penaltyRate: Number(values.claimPenaltyRate),
        reason: values.claimReason?.trim() || undefined,
      });
      antMessage.success('新建扣款成功');
      setCreateOpen(false);
      createForm.resetFields();
      actionRef.current?.reload();
    } catch {
      antMessage.error('新建扣款失败');
    }
  };

  const confirmReject = async () => {
    if (!rejectTarget) return;
    try {
      await qualityClaimService.reject(rejectTarget.id, rejectReason.trim() || undefined);
      antMessage.success('驳回成功');
      setRejectTarget(null);
      setRejectReason('');
      actionRef.current?.reload();
    } catch {
      antMessage.error('驳回失败');
    }
  };

  const columns: ProColumns<QualityClaim>[] = [
    { title: '扣款单号', dataIndex: 'claimNo', width: 180 },
    { title: '采购单 ID', dataIndex: 'poId', width: 110, hideInSearch: true },
    { title: '供应商 ID', dataIndex: 'supplierId', width: 110, valueType: 'digit' },
    { title: '应付单 ID', dataIndex: 'payableId', width: 110, hideInSearch: true, render: (_, r) => r.payableId ?? '—' },
    { title: 'SKU', dataIndex: 'sku', width: 130 },
    { title: '品名', dataIndex: 'itemName', width: 130, hideInSearch: true, render: (_, r) => r.itemName ?? '—' },
    {
      title: '质检状态',
      dataIndex: 'qualityStatus',
      width: 120,
      hideInSearch: true,
      render: (_, r) => r.qualityStatus ?? '—',
    },
    {
      title: '扣款数量',
      dataIndex: 'claimQty',
      width: 110,
      hideInSearch: true,
      render: (_, r) => amountText(r.claimQty),
    },
    {
      title: '单价',
      dataIndex: 'unitPrice',
      width: 100,
      hideInSearch: true,
      render: (_, r) => amountText(r.unitPrice),
    },
    {
      title: '扣款比例',
      dataIndex: 'penaltyRate',
      width: 100,
      hideInSearch: true,
      render: (_, r) => amountText(r.penaltyRate),
    },
    {
      title: '扣款金额',
      dataIndex: 'claimAmount',
      width: 120,
      hideInSearch: true,
      render: (_, r) => amountText(r.claimAmount),
    },
    { title: '币种', dataIndex: 'currencyCode', width: 80, hideInSearch: true },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(STATUS_LABEL).map(([value, { text }]) => ({ value, label: text })),
      },
      render: (_, r) => {
        const m = STATUS_LABEL[r.status] ?? { text: r.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '原因',
      dataIndex: 'reason',
      hideInSearch: true,
      render: (_, r) => r.reason ?? '—',
    },
    {
      title: '操作',
      valueType: 'option',
      width: 170,
      render: (_, r) => {
        if (!canManage) return null;
        const actions: React.ReactNode[] = [];
        if (r.status === 'DRAFT') {
          actions.push(
            <Button key="submit" type="link" size="small" onClick={() => run(r.id, 'submit', '提交')}>
              提交
            </Button>,
          );
        }
        if (r.status === 'SUBMITTED') {
          actions.push(
            <Button key="approve" type="link" size="small" onClick={() => run(r.id, 'approve', '审批')}>
              审批
            </Button>,
          );
        }
        if (r.status === 'SUBMITTED' || r.status === 'APPROVED') {
          actions.push(
            <Button
              key="reject"
              type="link"
              size="small"
              danger
              onClick={() => {
                setRejectTarget(r);
                setRejectReason('');
              }}
            >
              驳回
            </Button>,
          );
        }
        if (r.status === 'APPROVED') {
          actions.push(
            <Button key="settle" type="link" size="small" onClick={() => run(r.id, 'settle', '结算')}>
              结算
            </Button>,
          );
        }
        return actions.length ? <Space size={0}>{actions}</Space> : null;
      },
    },
  ];

  return (
    <>
      <ProTable<QualityClaim>
        headerTitle="采购质量扣款单"
        actionRef={actionRef}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        toolBarRender={() =>
          canManage
            ? [
                <Button
                  key="create"
                  type="primary"
                  onClick={() => {
                    createForm.resetFields();
                    createForm.setFieldsValue({ claimPenaltyRate: '1' });
                    setCreateOpen(true);
                  }}
                >
                  新建扣款
                </Button>,
              ]
            : []
        }
        request={async (params) => {
          const data = await qualityClaimService.list({
            status: (params.status as string) || undefined,
            supplierId: params.supplierId ? Number(params.supplierId) : undefined,
          });
          return { data, total: data.length, success: true };
        }}
        pagination={{ pageSize: 20 }}
      />
      <Modal
        title="新建质量扣款单"
        open={createOpen}
        onOk={confirmCreate}
        onCancel={() => setCreateOpen(false)}
        okText="确认"
        cancelText="返回"
      >
        <Form form={createForm} layout="vertical">
          <Form.Item
            label="采购单 ID"
            name="claimPoId"
            rules={[{ required: true, message: '请输入采购单 ID' }]}
          >
            <Input placeholder="采购订单 ID" />
          </Form.Item>
          <Form.Item label="SKU" name="claimSku" rules={[{ required: true, message: '请输入 SKU' }]}>
            <Input placeholder="不合格/换货明细的 SKU" />
          </Form.Item>
          <Form.Item
            label="扣款比例"
            name="claimPenaltyRate"
            rules={[
              { required: true, message: '请输入扣款比例' },
              {
                validator: (_, value: string) => {
                  const n = Number(value);
                  return Number.isFinite(n) && n > 0 && n <= 1
                    ? Promise.resolve()
                    : Promise.reject(new Error('扣款比例须在 (0, 1] 之间'));
                },
              },
            ]}
          >
            <Input placeholder="0 < 比例 ≤ 1，默认 1" />
          </Form.Item>
          <Form.Item label="原因" name="claimReason">
            <Input.TextArea placeholder="请填写质量差异原因" maxLength={255} rows={3} />
          </Form.Item>
        </Form>
      </Modal>
      <Modal
        title="驳回扣款单"
        open={rejectTarget != null}
        onOk={confirmReject}
        onCancel={() => setRejectTarget(null)}
        okText="确认"
        cancelText="返回"
      >
        <Input.TextArea
          placeholder="请填写驳回原因"
          value={rejectReason}
          maxLength={255}
          onChange={(e) => setRejectReason(e.target.value)}
          rows={3}
        />
      </Modal>
    </>
  );
}
