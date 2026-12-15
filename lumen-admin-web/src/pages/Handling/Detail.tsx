/**
 * Lumen Admin — 转运任务详情（Iteration 4.24, T4）.
 *
 * V52 两台状态机（规格 §3.2）：
 *   TS PENDING→到位 / ARRIVED→启动装卸 / LOADING→换装完成 / TRANSFERRED→离场；
 *     三条 exception 守卫为 system，不出按钮。
 *   HD SCHEDULED→派工开工 / LOADING→作业完成 / LOADING→上报异常。
 * 装卸工单粒度小，不设独立路由：在本页表格呈现，用 4.24-T1 补的 GET /orders?taskId= 取数。
 */

import { App, Button, Descriptions, Form, Input, InputNumber, Modal, Select, Space, Spin, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { handlingService } from '@/services/handling/handling';
import type { HandlingOrderView, LoadStrategyView, TaskView } from '@/services/handling/handling';
import { TS_MODE_LABEL, TS_STATUS_LABEL } from '@/pages/Handling/List';

const HD_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  SCHEDULED: { text: '待派工', color: 'default' },
  LOADING: { text: '作业中', color: 'processing' },
  COMPLETED: { text: '已完成', color: 'green' },
  EXCEPTION: { text: '异常', color: 'red' },
};

const WORK_TYPE_LABEL: Record<string, string> = {
  LOAD: '装货',
  UNLOAD: '卸货',
  BOTH: '换装',
};

const STRATEGY_LABEL: Record<string, string> = {
  DIRECT_LOAD: '直装',
  BUFFER: '暂存',
};

/** TS action → 按钮文案，逐格对应 V52 合法出边。 */
const TS_ACTIONS: Record<string, { label: string; action: string }[]> = {
  PENDING: [{ label: '到位', action: 'arrive' }],
  ARRIVED: [{ label: '启动装卸', action: 'load' }],
  LOADING: [{ label: '换装完成', action: 'transfer' }],
  TRANSFERRED: [{ label: '离场', action: 'depart' }],
};

export default function HandlingDetailPage() {
  const { id } = useParams();
  const taskId = Number(id);
  const nav = useNavigate();
  const access = useAccess();
  const { message } = App.useApp();

  const [data, setData] = useState<TaskView | null>(null);
  const [strategy, setStrategy] = useState<LoadStrategyView | null>(null);
  const [orders, setOrders] = useState<HandlingOrderView[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [exceptionId, setExceptionId] = useState<number | null>(null);
  const [orderOpen, setOrderOpen] = useState(false);
  const [exceptionForm] = Form.useForm();
  const [orderForm] = Form.useForm();

  const load = useCallback(async () => {
    if (!Number.isFinite(taskId)) return;
    setLoading(true);
    try {
      const task = await handlingService.getTask(taskId);
      setData(task);
      const [s, rows] = await Promise.all([
        handlingService.strategy(taskId),
        handlingService.listOrders({ taskId }),
      ]);
      setStrategy(s);
      setOrders(rows ?? []);
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false);
    }
  }, [taskId]);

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

  if (loading && !data) {
    return (
      <div style={{ padding: 48, textAlign: 'center' }}>
        <Spin />
      </div>
    );
  }

  const status = data?.tsStatus ?? '';
  const statusMeta = TS_STATUS_LABEL[status] ?? { text: status, color: 'default' };
  const canOrder = access.canRead('handling:order');
  const tsActions = access.canRead('handling:advance') ? (TS_ACTIONS[status] ?? []) : [];

  const orderColumns: ColumnsType<HandlingOrderView> = [
    { title: '工单号', dataIndex: 'handlingNo', width: 170 },
    {
      title: '作业类型',
      dataIndex: 'workType',
      width: 100,
      render: (v) => WORK_TYPE_LABEL[v ?? ''] ?? (v ?? '—'),
    },
    { title: '资源 ID', dataIndex: 'resourceId', width: 90 },
    { title: '作业人员 ID', dataIndex: 'handlerId', width: 110 },
    {
      title: '状态',
      dataIndex: 'hdStatus',
      width: 100,
      render: (v) => {
        const m = HD_STATUS_LABEL[v ?? ''] ?? { text: v ?? '—', color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '操作',
      width: 200,
      render: (_, row) => (
        <Space size={4} wrap>
          {canOrder && row.hdStatus === 'SCHEDULED' && (
            <Button
              type="link"
              loading={busy}
              onClick={() => void run(() => handlingService.startOrder(row.id), '已派工开工')}
            >
              派工开工
            </Button>
          )}
          {canOrder && row.hdStatus === 'LOADING' && (
            <>
              <Button
                type="link"
                loading={busy}
                onClick={() => void run(() => handlingService.completeOrder(row.id), '作业已完成')}
              >
                作业完成
              </Button>
              <Button type="link" danger onClick={() => setExceptionId(row.id)}>
                上报异常
              </Button>
            </>
          )}
        </Space>
      ),
    },
  ];

  return (
    <div>
      <Space style={{ marginBottom: 16, flexWrap: 'wrap' }}>
        <Button onClick={() => nav('/handling/tasks')}>返回列表</Button>
        {tsActions.map((a) => (
          <Button
            key={a.action}
            type={a.action === 'depart' ? 'primary' : 'default'}
            loading={busy}
            onClick={() => void run(() => handlingService.advance(taskId, { action: a.action }), a.label)}
          >
            {a.label}
          </Button>
        ))}
        {canOrder && <Button onClick={() => setOrderOpen(true)}>新建工单</Button>}
      </Space>

      <Descriptions title="转运任务" bordered column={3} size="small">
        <Descriptions.Item label="任务号">{data?.taskNo ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="状态">
          <Tag color={statusMeta.color}>{statusMeta.text}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="转运方式">
          {TS_MODE_LABEL[data?.tsMode ?? ''] ?? (data?.tsMode ?? '—')}
        </Descriptions.Item>
        <Descriptions.Item label="委托单 ID">{data?.orderId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="起始段 ID">{data?.fromSegmentId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="目标段 ID">{data?.toSegmentId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="中转枢纽 ID">{data?.transitHubId ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="计划时间">{data?.plannedAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="实际时间">{data?.actualAt ?? '—'}</Descriptions.Item>
        <Descriptions.Item label="备注" span={3}>
          {data?.remark ?? '—'}
        </Descriptions.Item>
      </Descriptions>

      {strategy && (
        <Descriptions title="装卸策略" bordered column={2} size="small" style={{ marginTop: 16 }}>
          <Descriptions.Item label="建议策略">
            <Tag color="blue">{STRATEGY_LABEL[strategy.strategy ?? ''] ?? strategy.strategy ?? '—'}</Tag>
          </Descriptions.Item>
          <Descriptions.Item label="判定依据">{strategy.reason ?? '—'}</Descriptions.Item>
        </Descriptions>
      )}

      <Table<HandlingOrderView>
        style={{ marginTop: 16 }}
        rowKey="id"
        title={() => '装卸作业工单'}
        columns={orderColumns}
        dataSource={orders}
        pagination={false}
        size="small"
        locale={{ emptyText: '暂无工单' }}
      />

      <Modal
        title="上报工单异常"
        open={exceptionId !== null}
        onCancel={() => setExceptionId(null)}
        onOk={async () => {
          const values = await exceptionForm.validateFields();
          await run(
            () => handlingService.exceptionOrder(exceptionId as number, String(values.reason)),
            '异常已上报',
          );
          setExceptionId(null);
          exceptionForm.resetFields();
        }}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form form={exceptionForm} name="handlingExceptionForm" layout="vertical" preserve={false}>
          <Form.Item name="reason" label="异常原因" rules={[{ required: true, message: '请填写原因' }]}>
            <Input.TextArea rows={3} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        title="新建装卸工单"
        open={orderOpen}
        onCancel={() => setOrderOpen(false)}
        onOk={async () => {
          const values = await orderForm.validateFields();
          await run(
            () => handlingService.createOrder({ ...values, transshipmentTaskId: taskId }),
            '工单已创建',
          );
          setOrderOpen(false);
          orderForm.resetFields();
        }}
        confirmLoading={busy}
        destroyOnClose
      >
        <Form
          form={orderForm}
          name="handlingOrderCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{ workType: 'LOAD' }}
        >
          <Form.Item name="workType" label="作业类型" rules={[{ required: true }]}>
            <Select
              options={Object.entries(WORK_TYPE_LABEL).map(([value, label]) => ({ value, label }))}
            />
          </Form.Item>
          <Form.Item name="resourceId" label="资源 ID">
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="handlerId" label="作业人员 ID">
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}
