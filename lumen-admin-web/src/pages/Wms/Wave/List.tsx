/**
 * Lumen Admin — WMS 拣货波次列表（Iteration 4.54）.
 *
 * 对应后端 `/api/v1/wms/pick-waves`（5 端点）：
 *   列表 / 详情（含任务）/ 新建（多张 PICKING 出库单）/ 任务拣货 / 取消（仅 PENDING）。
 * 拣货委托后端 `OutboundService.pickLine`，到量自动翻出库单 REVIEW。
 */

import type { ProColumns } from '@ant-design/pro-components';
import { ProTable } from '@ant-design/pro-components';
import {
  App,
  Button,
  Drawer,
  Form,
  Input,
  InputNumber,
  Space,
  Table,
  Tag,
} from 'antd';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { pickWaveService, WAVE_PERMS } from '@/services/wms/wave';
import type { PickTaskVO, PickWaveVO } from '@/services/wms/wave';

export const WAVE_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待拣货', color: 'default' },
  PICKING: { text: '拣货中', color: 'blue' },
  COMPLETED: { text: '已完成', color: 'green' },
  CANCELLED: { text: '已取消', color: 'red' },
};

export const TASK_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PENDING: { text: '待拣', color: 'default' },
  PICKING: { text: '拣货中', color: 'blue' },
  PICKED: { text: '已拣', color: 'green' },
  CANCELLED: { text: '已取消', color: 'red' },
};

interface WaveFormValues {
  warehouseId: number;
  noteIdsText: string;
  remark?: string;
}

function parseNoteIds(text: string | undefined): number[] {
  return (text ?? '')
    .split(/[,\s，]+/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
    .map((s) => Number(s))
    .filter((n) => Number.isFinite(n) && n > 0);
}

export default function WaveListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState<PickWaveVO | null>(null);
  const [pickQty, setPickQty] = useState<Record<number, number>>({});
  const [form] = Form.useForm<WaveFormValues>();

  const initPickQty = (wave: PickWaveVO) => {
    const map: Record<number, number> = {};
    (wave.tasks ?? []).forEach((t) => {
      const remaining = Number(t.qty) - Number(t.pickedQty ?? 0);
      map[t.id] = remaining > 0 ? remaining : 0;
    });
    setPickQty(map);
  };

  const openDetail = async (id: number) => {
    setDetailOpen(true);
    try {
      const wave = await pickWaveService.get(id);
      setDetail(wave);
      initPickQty(wave);
    } catch {
      /* 拦截器已提示 */
    }
  };

  const doPick = async (task: PickTaskVO) => {
    if (!detail) return;
    const qty = pickQty[task.id];
    if (!qty || qty <= 0) {
      message.warning('请输入拣货数量');
      return;
    }
    try {
      const updated = await pickWaveService.pickTask(detail.id, task.id, { qty });
      setDetail(updated);
      initPickQty(updated);
      message.success('拣货成功');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const doCancel = async (id: number) => {
    try {
      await pickWaveService.cancel(id);
      message.success('波次已取消');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submitCreate = async () => {
    const values = await form.validateFields();
    const noteIds = parseNoteIds(values.noteIdsText);
    if (noteIds.length === 0) {
      message.warning('请填写至少 1 个出库单 ID');
      return;
    }
    setSaving(true);
    try {
      await pickWaveService.create({
        warehouseId: values.warehouseId,
        noteIds,
        remark: values.remark,
      });
      message.success('波次已创建');
      setCreateOpen(false);
      form.resetFields();
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const columns: ProColumns<PickWaveVO>[] = [
    { title: '波次号', dataIndex: 'waveNo', width: 190 },
    { title: '仓库 ID', dataIndex: 'warehouseId', width: 100, hideInSearch: true },
    { title: '任务数', dataIndex: 'taskCount', width: 90, hideInSearch: true },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(WAVE_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, row) => {
        const m = WAVE_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '备注', dataIndex: 'remark', width: 200, hideInSearch: true, ellipsis: true },
    {
      title: '操作',
      valueType: 'option',
      width: 160,
      render: (_, row) => {
        const actions = [
          <Button key="detail" type="link" size="small" onClick={() => void openDetail(row.id)}>
            详情
          </Button>,
        ];
        if (row.status === 'PENDING' && access.canRead(WAVE_PERMS.cancel)) {
          actions.push(
            <Button key="cancel" type="link" size="small" onClick={() => void doCancel(row.id)}>
              取消
            </Button>,
          );
        }
        return actions;
      },
    },
  ];

  const taskColumns = [
    { title: '任务 ID', dataIndex: 'id', width: 90 },
    {
      title: '出库单',
      dataIndex: 'outboundNoteId',
      width: 120,
      render: (_: unknown, t: PickTaskVO) => `出库单 ${t.outboundNoteId}`,
    },
    { title: '库位 ID', dataIndex: 'locationId', width: 90 },
    { title: '货品 ID', dataIndex: 'itemId', width: 90 },
    { title: '应拣', dataIndex: 'qty', width: 80 },
    { title: '已拣', dataIndex: 'pickedQty', width: 80 },
    {
      title: '状态',
      dataIndex: 'status',
      width: 90,
      render: (_: unknown, t: PickTaskVO) => {
        const m = TASK_STATUS_LABEL[t.status] ?? { text: t.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    {
      title: '拣货',
      key: 'pick',
      render: (_: unknown, t: PickTaskVO) => {
        if (t.status !== 'PENDING' && t.status !== 'PICKING') {
          return '—';
        }
        return (
          <Space size={4}>
            <InputNumber
              size="small"
              min={0.0001}
              style={{ width: 96 }}
              value={pickQty[t.id]}
              onChange={(v) =>
                setPickQty((prev) => ({ ...prev, [t.id]: v == null ? 0 : Number(v) }))
              }
            />
            <Button
              size="small"
              type="link"
              disabled={!access.canRead(WAVE_PERMS.pick)}
              onClick={() => void doPick(t)}
            >
              拣货
            </Button>
          </Space>
        );
      },
    },
  ];

  return (
    <>
      <ProTable<PickWaveVO>
        headerTitle="拣货波次列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await pickWaveService.list({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.waveNo as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools = [];
          if (access.canRead(WAVE_PERMS.create)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建波次
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建波次"
        width={520}
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submitCreate()}>
            保存
          </Button>
        }
      >
        <Form form={form} name="pickWaveCreateForm" layout="vertical" preserve={false}>
          <Form.Item
            name="warehouseId"
            label="仓库 ID"
            rules={[{ required: true, message: '请填写仓库 ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item
            name="noteIdsText"
            label="出库单 ID 列表"
            rules={[{ required: true, message: '请填写出库单 ID' }]}
          >
            <Input placeholder="多个 ID 用逗号分隔，如 11,12" />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" />
          </Form.Item>
        </Form>
      </Drawer>

      <Drawer
        title="波次详情"
        width={860}
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        destroyOnClose
      >
        {detail ? (
          <>
            <Space size={20} wrap style={{ marginBottom: 12 }}>
              <span>波次号：{detail.waveNo}</span>
              <span>仓库 ID：{detail.warehouseId}</span>
              <Tag color={(WAVE_STATUS_LABEL[detail.status] ?? { color: 'default' }).color}>
                {(WAVE_STATUS_LABEL[detail.status] ?? { text: detail.status }).text}
              </Tag>
            </Space>
            <Table<PickTaskVO>
              rowKey="id"
              size="small"
              pagination={false}
              dataSource={detail.tasks ?? []}
              columns={taskColumns}
            />
          </>
        ) : null}
      </Drawer>
    </>
  );
}
