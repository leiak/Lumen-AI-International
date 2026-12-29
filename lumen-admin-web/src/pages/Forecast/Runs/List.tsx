/**
 * Lumen Admin — 需求预测批次列表（Iteration 4.55）.
 *
 * 对应后端 `/api/v1/forecast/runs`（5 端点）：
 *   列表 / 详情（含预测明细）/ 新建（PENDING）/ 执行（PENDING→COMPLETED/FAILED）/ 校准（COMPLETED→RECALIBRATED）。
 * 货量预测按委托单创建时间归期，SMA + 置信区间，阈值预警与 MAPE 校准。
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
import { forecastRunService, FORECAST_PERMS } from '@/services/forecast/forecast';
import type {
  CreateForecastRunRequest,
  ForecastItemVO,
  ForecastRunVO,
} from '@/services/forecast/forecast';

export const RUN_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待执行', color: 'default' },
  RUNNING: { text: '执行中', color: 'processing' },
  COMPLETED: { text: '已完成', color: 'green' },
  FAILED: { text: '失败', color: 'red' },
  RECALIBRATED: { text: '已校准', color: 'cyan' },
};

export const DIMENSION_LABEL: Record<string, string> = {
  GLOBAL: '全量',
  CUSTOMER: '客户',
  ROUTE: '航线',
};

export const GRANULARITY_LABEL: Record<string, string> = {
  DAY: '日',
  WEEK: '周',
  MONTH: '月',
};

const DIMENSION_OPTIONS = Object.entries(DIMENSION_LABEL).map(([value, label]) => ({
  value,
  label,
}));

const GRANULARITY_OPTIONS = Object.entries(GRANULARITY_LABEL).map(([value, label]) => ({
  value,
  label,
}));

const CONFIDENCE_OPTIONS = [80, 90, 95, 99].map((v) => ({ value: v, label: `${v}%` }));

interface RunFormValues {
  dimensionType: string;
  dimensionKey?: string;
  granularity: string;
  lookbackPeriods: number;
  horizonPeriods: number;
  confidencePct: number;
  alertThreshold?: number;
  asOfDate?: string;
  remark?: string;
}

export default function ForecastRunListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState<ForecastRunVO | null>(null);
  const [form] = Form.useForm<RunFormValues>();

  const openDetail = async (id: number) => {
    setDetailOpen(true);
    try {
      setDetail(await forecastRunService.get(id));
    } catch {
      /* 拦截器已提示 */
    }
  };

  const doExecute = async (id: number) => {
    try {
      await forecastRunService.execute(id);
      message.success('预测执行完成');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const doRecalibrate = async (id: number) => {
    try {
      await forecastRunService.recalibrate(id);
      message.success('校准完成');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submitCreate = async () => {
    const values = await form.validateFields();
    const payload: CreateForecastRunRequest = {
      dimensionType: values.dimensionType,
      granularity: values.granularity,
      lookbackPeriods: Number(values.lookbackPeriods),
      horizonPeriods: Number(values.horizonPeriods),
      confidencePct: Number(values.confidencePct),
    };
    const key = values.dimensionKey?.trim();
    if (values.dimensionType !== 'GLOBAL' && key) {
      payload.dimensionKey = key;
    }
    if (values.alertThreshold != null) {
      payload.alertThreshold = Number(values.alertThreshold);
    }
    const asOf = values.asOfDate?.trim();
    if (asOf) {
      payload.asOfDate = asOf;
    }
    const remark = values.remark?.trim();
    if (remark) {
      payload.remark = remark;
    }
    setSaving(true);
    try {
      await forecastRunService.create(payload);
      message.success('预测批次已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<ForecastRunVO>[] = [
    { title: '批次号', dataIndex: 'runNo', width: 190 },
    {
      title: '维度',
      dataIndex: 'dimensionType',
      width: 110,
      valueType: 'select',
      fieldProps: { options: DIMENSION_OPTIONS },
      render: (_, row) => (
        <Tag>{DIMENSION_LABEL[row.dimensionType] ?? row.dimensionType}</Tag>
      ),
    },
    {
      title: '粒度',
      dataIndex: 'granularity',
      width: 80,
      hideInSearch: true,
      render: (_, row) => GRANULARITY_LABEL[row.granularity] ?? row.granularity,
    },
    {
      title: '窗口',
      key: 'window',
      width: 120,
      hideInSearch: true,
      render: (_, row) => `${row.lookbackPeriods} → ${row.horizonPeriods} 期`,
    },
    {
      title: '置信度',
      dataIndex: 'confidencePct',
      width: 90,
      hideInSearch: true,
      render: (_, row) => `${row.confidencePct}%`,
    },
    {
      title: '预警阈值',
      dataIndex: 'alertThreshold',
      width: 110,
      hideInSearch: true,
      render: (_, row) => row.alertThreshold ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(RUN_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, row) => {
        const m = RUN_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '备注', dataIndex: 'remark', width: 160, hideInSearch: true, ellipsis: true },
    {
      title: '操作',
      valueType: 'option',
      width: 190,
      render: (_, row) => {
        const actions = [
          <Button key="detail" type="link" size="small" onClick={() => void openDetail(row.id)}>
            详情
          </Button>,
        ];
        if (row.status === 'PENDING' && access.canRead(FORECAST_PERMS.execute)) {
          actions.push(
            <Button key="execute" type="link" size="small" onClick={() => void doExecute(row.id)}>
              执行
            </Button>,
          );
        }
        if (row.status === 'COMPLETED' && access.canRead(FORECAST_PERMS.recalibrate)) {
          actions.push(
            <Button
              key="recalibrate"
              type="link"
              size="small"
              onClick={() => void doRecalibrate(row.id)}
            >
              校准
            </Button>,
          );
        }
        return actions;
      },
    },
  ];

  const itemColumns = [
    { title: '期', dataIndex: 'periodIndex', width: 60 },
    {
      title: '期间',
      key: 'period',
      width: 210,
      render: (_: unknown, it: ForecastItemVO) => `${it.periodStart} ~ ${it.periodEnd}`,
    },
    { title: '预测值', dataIndex: 'forecastQty', width: 100 },
    {
      title: '区间',
      key: 'interval',
      width: 190,
      render: (_: unknown, it: ForecastItemVO) => `${it.lowerBound} ~ ${it.upperBound}`,
    },
    {
      title: '实际值',
      dataIndex: 'actualQty',
      width: 100,
      render: (_: unknown, it: ForecastItemVO) => it.actualQty ?? '—',
    },
    {
      title: '绝对误差',
      dataIndex: 'absError',
      width: 100,
      render: (_: unknown, it: ForecastItemVO) => it.absError ?? '—',
    },
    {
      title: '预警标记',
      dataIndex: 'alertFlag',
      width: 80,
      render: (_: unknown, it: ForecastItemVO) =>
        it.alertFlag ? <Tag color="red">预警</Tag> : '—',
    },
  ];

  return (
    <>
      <ProTable<ForecastRunVO>
        headerTitle="预测批次列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await forecastRunService.list({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.runNo as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
            dimensionType: (params.dimensionType as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools = [];
          if (access.canRead(FORECAST_PERMS.create)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建预测
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Modal
        title="新建预测"
        open={createOpen}
        onOk={() => void submitCreate()}
        okText="保存"
        confirmLoading={saving}
        onCancel={() => setCreateOpen(false)}
        destroyOnClose
      >
        <Form
          form={form}
          name="forecastRunCreateForm"
          layout="vertical"
          preserve={false}
          initialValues={{
            dimensionType: 'GLOBAL',
            granularity: 'MONTH',
            lookbackPeriods: 3,
            horizonPeriods: 3,
            confidencePct: 90,
          }}
        >
          <Form.Item
            name="dimensionType"
            label="维度类型"
            rules={[{ required: true, message: '请选择维度类型' }]}
          >
            <Select options={DIMENSION_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="dimensionKey"
            label="维度值"
            tooltip="CUSTOMER 填客户 ID；ROUTE 填 起运港-目的港（如 12-34）；GLOBAL 留空"
          >
            <Input placeholder="CUSTOMER=客户 ID；ROUTE=起运港-目的港" />
          </Form.Item>
          <Form.Item
            name="granularity"
            label="粒度"
            rules={[{ required: true, message: '请选择粒度' }]}
          >
            <Select options={GRANULARITY_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="lookbackPeriods"
            label="历史期数"
            rules={[{ required: true, message: '请填写历史期数' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item
            name="horizonPeriods"
            label="预测期数"
            rules={[{ required: true, message: '请填写预测期数' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item
            name="confidencePct"
            label="置信度(%)"
            rules={[{ required: true, message: '请选择置信度' }]}
          >
            <Select options={CONFIDENCE_OPTIONS} />
          </Form.Item>
          <Form.Item name="alertThreshold" label="预警阈值(kg)">
            <InputNumber min={0} style={{ width: '100%' }} placeholder="选填" />
          </Form.Item>
          <Form.Item name="asOfDate" label="基准日">
            <Input placeholder="YYYY-MM-DD，空则取当天" />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" />
          </Form.Item>
        </Form>
      </Modal>

      <Drawer
        title="预测详情"
        width={860}
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        destroyOnClose
      >
        {detail ? (
          <>
            <Descriptions bordered column={2} size="small" style={{ marginBottom: 16 }}>
              <Descriptions.Item label="批次号">{detail.runNo}</Descriptions.Item>
              <Descriptions.Item label="状态">
                <Tag
                  color={(RUN_STATUS_LABEL[detail.status] ?? { color: 'default' }).color}
                >
                  {(RUN_STATUS_LABEL[detail.status] ?? { text: detail.status }).text}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item label="维度">
                {DIMENSION_LABEL[detail.dimensionType] ?? detail.dimensionType}
                {detail.dimensionKey ? `（${detail.dimensionKey}）` : ''}
              </Descriptions.Item>
              <Descriptions.Item label="粒度">
                {GRANULARITY_LABEL[detail.granularity] ?? detail.granularity}
              </Descriptions.Item>
              <Descriptions.Item label="窗口">
                {detail.lookbackPeriods} 期历史 → {detail.horizonPeriods} 期预测
              </Descriptions.Item>
              <Descriptions.Item label="置信度">{detail.confidencePct}%</Descriptions.Item>
              <Descriptions.Item label="预警阈值">
                {detail.alertThreshold ?? '—'}
              </Descriptions.Item>
              <Descriptions.Item label="基准日">{detail.asOfDate}</Descriptions.Item>
              {detail.mape != null && (
                <Descriptions.Item label="MAPE">{detail.mape}%</Descriptions.Item>
              )}
              {detail.failReason && (
                <Descriptions.Item label="失败原因" span={2}>
                  {detail.failReason}
                </Descriptions.Item>
              )}
            </Descriptions>
            <Table<ForecastItemVO>
              rowKey="id"
              size="small"
              pagination={false}
              dataSource={detail.items ?? []}
              columns={itemColumns}
            />
          </>
        ) : null}
      </Drawer>
    </>
  );
}
