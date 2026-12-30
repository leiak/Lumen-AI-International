/**
 * Lumen Admin — 利润快照列表（Iteration 4.56）.
 *
 * 对应后端 `/api/v1/profit/snapshots`（GET 分页 / GET {id} 详情 / POST 创建 / POST {id}/compute 核算）：
 * 快照按委托单版本递增；核算 PENDING → RUNNING → COMPLETED/FAILED，
 * 详情含段级分摊明细（收入分摊/直接成本/公共成本/段毛利）与分润明细。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import {
  App,
  Button,
  Descriptions,
  Drawer,
  Form,
  Input,
  InputNumber,
  Modal,
  Select,
  Table,
  Tag,
} from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { PROFIT_PERMS, profitService } from '@/services/profit/profit';
import type {
  AllocationItemVO,
  CreateSnapshotRequest,
  ShareItemVO,
  ShareWeight,
  SnapshotVO,
} from '@/services/profit/profit';

export const BASIS_LABEL: Record<string, string> = {
  EQUAL: '按段均分',
  CUSTOM: '自定义权重',
};

export const SNAPSHOT_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待核算', color: 'default' },
  RUNNING: { text: '核算中', color: 'processing' },
  COMPLETED: { text: '已完成', color: 'green' },
  FAILED: { text: '失败', color: 'red' },
};

const BASIS_OPTIONS = Object.entries(BASIS_LABEL).map(([value, label]) => ({
  value,
  label,
}));

const STATUS_OPTIONS = Object.entries(SNAPSHOT_STATUS_LABEL).map(([value, { text }]) => ({
  value,
  label: text,
}));

interface SnapshotFormValues {
  orderId: number;
  basis: string;
  shares?: ShareWeight[];
  remark?: string;
}

export default function ProfitSnapshotsPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState<SnapshotVO | null>(null);
  const [form] = Form.useForm<SnapshotFormValues>();

  const openDetail = async (id: number) => {
    setDetailOpen(true);
    try {
      setDetail(await profitService.getSnapshot(id));
    } catch {
      /* 拦截器已提示 */
    }
  };

  const doCompute = async (id: number) => {
    try {
      await profitService.computeSnapshot(id);
      message.success('核算完成');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submitCreate = async () => {
    const values = await form.validateFields();
    const payload: CreateSnapshotRequest = {
      orderId: Number(values.orderId),
      basis: values.basis,
    };
    if (values.basis === 'CUSTOM') {
      payload.shares = (values.shares ?? [])
        .filter((s) => s != null)
        .map((s) => ({
          segmentId: Number(s.segmentId),
          weight: Number(s.weight),
        }));
    }
    const remark = values.remark?.trim();
    if (remark) {
      payload.remark = remark;
    }
    setSaving(true);
    try {
      await profitService.createSnapshot(payload);
      message.success('利润快照已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<SnapshotVO>[] = [
    { title: '快照单号', dataIndex: 'snapshotNo', width: 190 },
    {
      title: '委托单ID',
      dataIndex: 'orderId',
      width: 110,
      valueType: 'digit',
    },
    {
      title: '版本',
      dataIndex: 'snapshotVersion',
      width: 80,
      hideInSearch: true,
      render: (_, row) => `v${row.snapshotVersion}`,
    },
    {
      title: '分摊基线',
      dataIndex: 'basis',
      width: 120,
      hideInSearch: true,
      render: (_, row) => (
        <Tag>{BASIS_LABEL[row.basis] ?? row.basis}</Tag>
      ),
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      valueType: 'select',
      fieldProps: { options: STATUS_OPTIONS },
      render: (_, row) => {
        const m = SNAPSHOT_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '收入',
      dataIndex: 'revenueAmount',
      width: 120,
      hideInSearch: true,
    },
    {
      title: '成本',
      dataIndex: 'costAmount',
      width: 120,
      hideInSearch: true,
    },
    {
      title: '毛利',
      dataIndex: 'grossProfit',
      width: 120,
      hideInSearch: true,
    },
    {
      title: '分润合计',
      dataIndex: 'shareTotal',
      width: 110,
      hideInSearch: true,
    },
    {
      title: '留存收益',
      dataIndex: 'retainedProfit',
      width: 120,
      hideInSearch: true,
    },
    {
      title: '操作',
      valueType: 'option',
      width: 160,
      render: (_, row) => {
        const actions = [];
        if (access.canRead(PROFIT_PERMS.snapshotView)) {
          actions.push(
            <Button key="detail" type="link" size="small" onClick={() => void openDetail(row.id)}>
              详情
            </Button>,
          );
        }
        if (row.status === 'PENDING' && access.canRead(PROFIT_PERMS.snapshotCompute)) {
          actions.push(
            <Button key="compute" type="link" size="small" onClick={() => void doCompute(row.id)}>
              核算
            </Button>,
          );
        }
        return actions;
      },
    },
  ];

  const allocationColumns = [
    { title: '段ID', dataIndex: 'segmentId', width: 90 },
    {
      title: '段标签',
      dataIndex: 'segmentNoLabel',
      width: 110,
      render: (_: unknown, row: AllocationItemVO) => row.segmentNoLabel ?? '—',
    },
    { title: '运输方式', dataIndex: 'segmentMode', width: 100 },
    { title: '权重', dataIndex: 'basisValue', width: 90 },
    { title: '占比', dataIndex: 'ratio', width: 100 },
    { title: '分摊收入', dataIndex: 'revenueAllocated', width: 110 },
    { title: '直接成本', dataIndex: 'directCost', width: 110 },
    { title: '公共成本', dataIndex: 'sharedCost', width: 110 },
    { title: '成本合计', dataIndex: 'costAllocated', width: 110 },
    { title: '段毛利', dataIndex: 'grossProfit', width: 110 },
  ];

  const shareColumns = [
    { title: '规则ID', dataIndex: 'ruleId', width: 90 },
    { title: '合作方类型', dataIndex: 'partnerType', width: 110 },
    { title: '合作方ID', dataIndex: 'partnerId', width: 100 },
    { title: '分润基数', dataIndex: 'shareBase', width: 120 },
    { title: '分润比例', dataIndex: 'shareRate', width: 110 },
    { title: '分润金额', dataIndex: 'shareAmount', width: 120 },
  ];

  return (
    <>
      <ProTable<SnapshotVO>
        headerTitle="利润快照列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await profitService.listSnapshots({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.snapshotNo as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
            orderId: params.orderId ? Number(params.orderId) : undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools = [];
          if (access.canRead(PROFIT_PERMS.snapshotCreate)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建核算
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Modal
        title="新建利润核算"
        open={createOpen}
        onOk={() => void submitCreate()}
        okText="保存"
        confirmLoading={saving}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form
          form={form}
          name="profitSnapshotCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ basis: 'EQUAL' }}
        >
          <Form.Item
            name="orderId"
            label="委托单ID"
            rules={[{ required: true, message: '请填写委托单ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} placeholder="t_order.id" />
          </Form.Item>
          <Form.Item
            name="basis"
            label="分摊基线"
            rules={[{ required: true, message: '请选择分摊基线' }]}
          >
            <Select options={BASIS_OPTIONS} />
          </Form.Item>
          <Form.Item noStyle shouldUpdate={(prev, cur) => prev.basis !== cur.basis}>
            {({ getFieldValue }) =>
              getFieldValue('basis') === 'CUSTOM' ? (
                <Form.List name="shares">
                  {(fields, { add, remove }) => (
                    <>
                      {fields.map((field) => (
                        <div
                          key={field.key}
                          style={{ display: 'flex', gap: 8, alignItems: 'flex-start' }}
                        >
                          <Form.Item
                            name={[field.name, 'segmentId']}
                            rules={[{ required: true, message: '请填写段ID' }]}
                          >
                            <InputNumber
                              min={1}
                              placeholder="段ID"
                              style={{ width: 140 }}
                            />
                          </Form.Item>
                          <Form.Item
                            name={[field.name, 'weight']}
                            rules={[{ required: true, message: '请填写权重' }]}
                          >
                            <InputNumber
                              min={0.0001}
                              step={0.1}
                              placeholder="权重"
                              style={{ width: 140 }}
                            />
                          </Form.Item>
                          <Button type="link" onClick={() => remove(field.name)}>
                            删除
                          </Button>
                        </div>
                      ))}
                      <Button
                        type="dashed"
                        onClick={() => add({ segmentId: undefined, weight: 1 })}
                      >
                        新增段权重
                      </Button>
                    </>
                  )}
                </Form.List>
              ) : null
            }
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" />
          </Form.Item>
        </Form>
      </Modal>

      <Drawer
        title="利润快照详情"
        width={1000}
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        destroyOnClose
      >
        {detail ? (
          <>
            <Descriptions bordered column={2} size="small" style={{ marginBottom: 16 }}>
              <Descriptions.Item label="快照单号">{detail.snapshotNo}</Descriptions.Item>
              <Descriptions.Item label="状态">
                <Tag
                  color={(SNAPSHOT_STATUS_LABEL[detail.status] ?? { color: 'default' }).color}
                >
                  {(SNAPSHOT_STATUS_LABEL[detail.status] ?? { text: detail.status }).text}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item label="委托单ID">{detail.orderId}</Descriptions.Item>
              <Descriptions.Item label="版本">v{detail.snapshotVersion}</Descriptions.Item>
              <Descriptions.Item label="分摊基线">
                {BASIS_LABEL[detail.basis] ?? detail.basis}
                {detail.basisDetail ? `（${detail.basisDetail}）` : ''}
              </Descriptions.Item>
              <Descriptions.Item label="币种">{detail.currencyCode}</Descriptions.Item>
              <Descriptions.Item label="收入">{detail.revenueAmount}</Descriptions.Item>
              <Descriptions.Item label="成本">{detail.costAmount}</Descriptions.Item>
              <Descriptions.Item label="毛利">{detail.grossProfit}</Descriptions.Item>
              <Descriptions.Item label="毛利率">{detail.grossMarginPct}%</Descriptions.Item>
              <Descriptions.Item label="分润合计">{detail.shareTotal}</Descriptions.Item>
              <Descriptions.Item label="留存收益">{detail.retainedProfit}</Descriptions.Item>
              <Descriptions.Item label="核算时间">
                {detail.computedAt ?? '—'}
              </Descriptions.Item>
              <Descriptions.Item label="备注">{detail.remark || '—'}</Descriptions.Item>
              {detail.failReason && (
                <Descriptions.Item label="失败原因" span={2}>
                  {detail.failReason}
                </Descriptions.Item>
              )}
            </Descriptions>
            <div style={{ fontWeight: 600, margin: '12px 0 8px' }}>段分摊明细</div>
            <Table<AllocationItemVO>
              rowKey="id"
              size="small"
              pagination={false}
              dataSource={detail.allocationItems ?? []}
              columns={allocationColumns}
              scroll={{ x: 1000 }}
              style={{ marginBottom: 16 }}
            />
            <div style={{ fontWeight: 600, margin: '12px 0 8px' }}>分润明细</div>
            <Table<ShareItemVO>
              rowKey="id"
              size="small"
              pagination={false}
              dataSource={detail.shareItems ?? []}
              columns={shareColumns}
              scroll={{ x: 900 }}
            />
          </>
        ) : null}
      </Drawer>
    </>
  );
}
