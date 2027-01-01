/**
 * pages/Profit/Settlements/List — 分润结算单列表（Iteration 4.63）.
 *
 * 后端：`/api/v1/profit/settlements`（V70，权限 352..357）。
 * 结算单按合作方聚合 COMPLETED 快照的分润明细；状态 DRAFT→CONFIRMED→PAID，
 * DRAFT/CONFIRMED 可 CANCELLED（取消释放明细）。操作见详情页。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import { App, Button, Form, Input, InputNumber, Modal, Select, Tag } from 'antd';
import { useRef, useState } from 'react';
import type { ActionType } from '@ant-design/pro-components';
import { useNavigate } from 'react-router-dom';
import type { ReactNode } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { SETTLEMENT_PERMS, settlementService } from '@/services/profit/profit';
import type { SettlementVO } from '@/services/profit/profit';

const PARTNER_TYPE_LABEL: Record<string, { text: string; color: string }> = {
  CARRIER: { text: '承运商', color: 'geekblue' },
  SALES: { text: '销售', color: 'purple' },
};

const SETTLE_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  CONFIRMED: { text: '已确认', color: 'processing' },
  PAID: { text: '已付款', color: 'success' },
  CANCELLED: { text: '已取消', color: 'error' },
};

function partnerTag(t?: string) {
  const m = PARTNER_TYPE_LABEL[t ?? ''] ?? { text: t ?? '—', color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

function statusTag(status?: string) {
  const m = SETTLE_STATUS_LABEL[status ?? ''] ?? { text: status ?? '—', color: 'default' };
  return <Tag color={m.color}>{m.text}</Tag>;
}

export default function ProfitSettlementsPage() {
  const nav = useNavigate();
  const { message } = App.useApp();
  const access = useAccess();
  const actionRef = useRef<ActionType>();
  const [form] = Form.useForm();
  const [createOpen, setCreateOpen] = useState(false);
  const [creating, setCreating] = useState(false);

  if (!access.canRead(SETTLEMENT_PERMS.list)) {
    return (
      <div style={{ padding: 24 }}>
        <h2>无权访问</h2>
        <p>{`当前账号缺少 ${SETTLEMENT_PERMS.list} 权限`}</p>
      </div>
    );
  }

  const columns: ProColumns<SettlementVO>[] = [
    { title: '结算单号', dataIndex: 'settlementNo', width: 180 },
    {
      title: '合作方类型',
      dataIndex: 'partnerType',
      width: 100,
      render: (_, row) => partnerTag(row.partnerType),
    },
    { title: '合作方ID', dataIndex: 'partnerId', width: 90 },
    { title: '快照数', dataIndex: 'snapshotCount', width: 80, render: (v) => v ?? 0 },
    {
      title: '分润合计',
      dataIndex: 'shareTotal',
      width: 150,
      render: (_, row) =>
        `${Number(row.shareTotal ?? 0).toFixed(2)} ${row.currencyCode ?? 'CNY'}`,
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (_, row) => statusTag(row.status),
    },
    {
      title: '付款凭证',
      dataIndex: 'paymentRef',
      width: 140,
      render: (v) => v ?? '—',
    },
    { title: '创建时间', dataIndex: 'createdAt', width: 170, render: (v) => v ?? '—' },
    {
      title: '操作',
      valueType: 'option',
      width: 80,
      fixed: 'right',
      render: (_, row) => {
        const ops: ReactNode[] = [];
        if (access.canRead(SETTLEMENT_PERMS.view)) {
          ops.push(
            <a key="view" onClick={() => nav(`/profit/settlements/${row.id}`)}>
              查看
            </a>,
          );
        }
        return ops;
      },
    },
  ];

  const submitCreate = async () => {
    const values = await form.validateFields();
    setCreating(true);
    try {
      const raw = (values.snapshotIdsRaw ?? '') as string;
      const snapshotIds = raw
        .split(/[,，\s]+/)
        .map((x) => Number(x.trim()))
        .filter((x) => Number.isFinite(x) && x > 0);
      await settlementService.create({
        partnerType: values.partnerType,
        partnerId: Number(values.partnerId),
        snapshotIds: snapshotIds.length > 0 ? snapshotIds : undefined,
      });
      message.success('结算单已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setCreating(false);
    }
  };

  return (
    <>
      <ProTable<SettlementVO>
      rowKey="id"
      columns={columns}
      actionRef={actionRef}
      cardBordered
      search={false}
      options={false}
      headerTitle="分润结算单"
      request={async (params) => {
        const res = await settlementService.page({
          pageNum: params.current ?? 1,
          pageSize: params.pageSize ?? 20,
        });
        return { data: res.records, total: res.total, success: true };
      }}
      toolBarRender={() => {
        const tools: ReactNode[] = [];
        if (access.canRead(SETTLEMENT_PERMS.create)) {
          tools.push(
            <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
              新建结算单
            </Button>,
          );
        }
        return tools;
      }}
      pagination={{ defaultPageSize: 20 }}
      />

      <Modal
        title="新建分润结算单"
        open={createOpen}
        onCancel={() => setCreateOpen(false)}
        onOk={() => void submitCreate()}
        confirmLoading={creating}
        destroyOnClose
      >
        <Form form={form} name="profitSettlementCreate" layout="vertical" preserve={false}>
          <Form.Item
            name="partnerType"
            label="合作方类型"
            rules={[{ required: true, message: '请选择合作方类型' }]}
            initialValue="CARRIER"
          >
            <Select
              options={[
                { value: 'CARRIER', label: '承运商' },
                { value: 'SALES', label: '销售' },
              ]}
            />
          </Form.Item>
          <Form.Item
            name="partnerId"
            label="合作方ID"
            rules={[{ required: true, message: '请填写合作方 ID' }]}
          >
            <InputNumber min={1} style={{ width: 220 }} />
          </Form.Item>
          <Form.Item
            name="snapshotIdsRaw"
            label="快照 ID（可选，逗号分隔）"
            extra="留空则聚合该合作方全部 COMPLETED 快照的未结算分润明细"
          >
            <Input placeholder="如：1,2,3" />
          </Form.Item>
        </Form>
      </Modal>
    </>
  );
}
