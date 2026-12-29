/**
 * Lumen Admin — WMS 移库单列表（Iteration 4.54）.
 *
 * 对应后端 `/api/v1/wms/move-orders`（7 端点）：
 *   列表 / 详情 / 新建 / 更新 / 删除 / 执行（原子转移库存）/ 取消。
 * 仅 DRAFT 可编辑、删除、执行、取消；DONE 执行后不可变更。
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
  Space,
  Table,
  Tag,
} from 'antd';
import type { ReactNode } from 'react';
import { useRef, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { moveOrderService, MOVE_PERMS } from '@/services/wms/move';
import type { MoveLineVO, MoveOrderVO, UpdateMoveRequest } from '@/services/wms/move';

export const MOVE_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  DONE: { text: '已完成', color: 'green' },
  CANCELLED: { text: '已取消', color: 'red' },
};

interface MoveLineFormValue {
  itemId: number;
  fromLocationId: number;
  toLocationId: number;
  qty: number;
}

interface MoveFormValues {
  warehouseId: number;
  reason?: string;
  remark?: string;
  lines: MoveLineFormValue[];
}

export default function MoveListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editing, setEditing] = useState<MoveOrderVO | null>(null);
  const [saving, setSaving] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState<MoveOrderVO | null>(null);
  const [form] = Form.useForm<MoveFormValues>();

  const openCreate = () => {
    setEditing(null);
    setDrawerOpen(true);
  };

  const openEdit = async (id: number) => {
    try {
      const order = await moveOrderService.get(id);
      setEditing(order);
      setDrawerOpen(true);
    } catch {
      /* 拦截器已提示 */
    }
  };

  const openDetail = async (id: number) => {
    setDetailOpen(true);
    try {
      setDetail(await moveOrderService.get(id));
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submit = async () => {
    const values = await form.validateFields();
    setSaving(true);
    try {
      if (editing) {
        const body: UpdateMoveRequest = {
          reason: values.reason,
          remark: values.remark,
          lines: values.lines,
        };
        await moveOrderService.update(editing.id, body);
        message.success('移库单已更新');
      } else {
        await moveOrderService.create({
          warehouseId: values.warehouseId,
          reason: values.reason,
          remark: values.remark,
          lines: values.lines,
        });
        message.success('移库单已创建');
      }
      setDrawerOpen(false);
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const runAction = async (fn: () => Promise<unknown>, okMsg: string) => {
    try {
      await fn();
      message.success(okMsg);
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const columns: ProColumns<MoveOrderVO>[] = [
    { title: '移库单号', dataIndex: 'moveNo', width: 190 },
    { title: '仓库 ID', dataIndex: 'warehouseId', width: 100, hideInSearch: true },
    {
      title: '原因',
      dataIndex: 'reason',
      width: 180,
      hideInSearch: true,
      ellipsis: true,
      render: (_, row) => row.reason ?? '—',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 100,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(MOVE_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, row) => {
        const m = MOVE_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '备注', dataIndex: 'remark', width: 180, hideInSearch: true, ellipsis: true },
    {
      title: '操作',
      valueType: 'option',
      width: 300,
      render: (_, row) => {
        const actions: ReactNode[] = [
          <Button key="detail" type="link" size="small" onClick={() => void openDetail(row.id)}>
            详情
          </Button>,
        ];
        if (row.status === 'DRAFT') {
          if (access.canRead(MOVE_PERMS.update)) {
            actions.push(
              <Button key="edit" type="link" size="small" onClick={() => void openEdit(row.id)}>
                编辑
              </Button>,
            );
          }
          if (access.canRead(MOVE_PERMS.execute)) {
            actions.push(
              <Button
                key="execute"
                type="link"
                size="small"
                onClick={() => void runAction(() => moveOrderService.execute(row.id), '移库已执行')}
              >
                执行
              </Button>,
            );
          }
          if (access.canRead(MOVE_PERMS.cancel)) {
            actions.push(
              <Button
                key="cancel"
                type="link"
                size="small"
                onClick={() => void runAction(() => moveOrderService.cancel(row.id), '移库已取消')}
              >
                取消
              </Button>,
            );
          }
          if (access.canRead(MOVE_PERMS.update)) {
            actions.push(
              <Button
                key="remove"
                type="link"
                size="small"
                danger
                onClick={() => void runAction(() => moveOrderService.remove(row.id), '移库单已删除')}
              >
                删除
              </Button>,
            );
          }
        }
        return actions;
      },
    },
  ];

  const initialValues: Partial<MoveFormValues> = editing
    ? {
        warehouseId: editing.warehouseId,
        reason: editing.reason,
        remark: editing.remark,
        lines: (editing.lines ?? []).map((l) => ({
          itemId: l.itemId,
          fromLocationId: l.fromLocationId,
          toLocationId: l.toLocationId,
          qty: l.qty,
        })),
      }
    : { lines: [{} as MoveLineFormValue] };

  const lineColumns = [
    { title: '行号', dataIndex: 'lineNo', width: 70 },
    { title: '货品 ID', dataIndex: 'itemId', width: 100 },
    { title: '源库位 ID', dataIndex: 'fromLocationId', width: 110 },
    { title: '目标库位 ID', dataIndex: 'toLocationId', width: 110 },
    { title: '数量', dataIndex: 'qty', width: 100 },
  ];

  return (
    <>
      <ProTable<MoveOrderVO>
        headerTitle="移库单列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await moveOrderService.list({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.moveNo as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead(MOVE_PERMS.create)) {
            tools.push(
              <Button key="create" type="primary" onClick={openCreate}>
                新建移库
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title={editing ? '编辑移库单' : '新建移库单'}
        width={760}
        open={drawerOpen}
        onClose={() => setDrawerOpen(false)}
        destroyOnClose
        extra={
          <Button type="primary" loading={saving} onClick={() => void submit()}>
            保存
          </Button>
        }
      >
        <Form
          key={editing ? `edit-${editing.id}` : 'create'}
          form={form}
          name="moveOrderForm"
          layout="vertical"
          preserve={false}
          initialValues={initialValues}
        >
          <Form.Item
            name="warehouseId"
            label="仓库 ID"
            rules={[{ required: true, message: '请填写仓库 ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} disabled={Boolean(editing)} />
          </Form.Item>
          <Form.Item name="reason" label="移库原因">
            <Input placeholder="选填，如 库内移位" maxLength={255} />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填" maxLength={500} />
          </Form.Item>
          <Form.List name="lines">
            {(fields, { add, remove }) => (
              <>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" wrap size={8}>
                    <Form.Item
                      name={[field.name, 'itemId']}
                      label="货品 ID"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={1} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'fromLocationId']}
                      label="源库位 ID"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={1} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'toLocationId']}
                      label="目标库位 ID"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={1} style={{ width: 110 }} />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'qty']}
                      label="数量"
                      rules={[{ required: true, message: '必填' }]}
                    >
                      <InputNumber min={0.0001} style={{ width: 110 }} />
                    </Form.Item>
                    {fields.length > 1 ? (
                      <Button type="link" danger onClick={() => remove(field.name)}>
                        移除
                      </Button>
                    ) : null}
                  </Space>
                ))}
                <Button type="dashed" block onClick={() => add()}>
                  添加明细行
                </Button>
              </>
            )}
          </Form.List>
        </Form>
      </Drawer>

      <Drawer
        title="移库单详情"
        width={760}
        open={detailOpen}
        onClose={() => setDetailOpen(false)}
        destroyOnClose
      >
        {detail ? (
          <>
            <Descriptions
              column={2}
              size="small"
              items={[
                { key: 'no', label: '移库单号', children: detail.moveNo },
                {
                  key: 'status',
                  label: '状态',
                  children: (
                    <Tag color={(MOVE_STATUS_LABEL[detail.status] ?? { color: 'default' }).color}>
                      {(MOVE_STATUS_LABEL[detail.status] ?? { text: detail.status }).text}
                    </Tag>
                  ),
                },
                { key: 'wh', label: '仓库 ID', children: detail.warehouseId },
                { key: 'reason', label: '原因', children: detail.reason ?? '—' },
                { key: 'remark', label: '备注', children: detail.remark ?? '—' },
                { key: 'exec', label: '执行时间', children: detail.executedAt ?? '—' },
              ]}
            />
            <Table<MoveLineVO>
              rowKey="id"
              size="small"
              pagination={false}
              style={{ marginTop: 12 }}
              dataSource={detail.lines ?? []}
              columns={lineColumns}
            />
          </>
        ) : null}
      </Drawer>
    </>
  );
}
