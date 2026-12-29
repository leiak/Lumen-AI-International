/**
 * Lumen Admin — WMS 盘点单列表（Iteration 4.54）.
 *
 * 对应后端 `/api/v1/wms/stock-counts`（10 端点）：
 *   列表 / 详情 / 新建 / 开始（快照）/ 补行 / 录数 / 提交（算差异）/ 差异调整 / 关闭（零差异）/ 取消。
 * 动作按状态 + 权限显隐：DRAFT 开始/取消；COUNTING 提交/取消 + 录数/补行；
 * SUBMITTED 调整/关闭。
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
import { stockCountService, STOCK_COUNT_PERMS } from '@/services/wms/stockCount';
import type {
  CreateStockCountRequest,
  StockCountLineVO,
  StockCountVO,
} from '@/services/wms/stockCount';

export const COUNT_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  COUNTING: { text: '盘点中', color: 'blue' },
  SUBMITTED: { text: '待调整', color: 'orange' },
  ADJUSTED: { text: '已调整', color: 'green' },
  CLOSED: { text: '已关闭', color: 'cyan' },
  CANCELLED: { text: '已取消', color: 'red' },
};

interface CountCreateFormValues {
  warehouseId: number;
  scopeLocationId?: number;
  scopeItemId?: number;
  remark?: string;
}

interface AddLineFormValues {
  locationId: number;
  itemId?: number;
  actualQty?: number;
  remark?: string;
}

export default function StockCountListPage() {
  const actionRef = useRef<{ reload: () => void } | undefined>(undefined);
  const access = useAccess();
  const { message } = App.useApp();

  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [detailOpen, setDetailOpen] = useState(false);
  const [detail, setDetail] = useState<StockCountVO | null>(null);
  const [actualMap, setActualMap] = useState<Record<number, number | undefined>>({});
  const [createForm] = Form.useForm<CountCreateFormValues>();
  const [addForm] = Form.useForm<AddLineFormValues>();

  const canUpdate = access.canRead(STOCK_COUNT_PERMS.update);

  const mergeDetail = (updated: StockCountVO) => {
    setDetail((prev) =>
      prev
        ? { ...prev, ...updated, lines: updated.lines ?? prev.lines ?? [] }
        : updated,
    );
  };

  const openDetail = async (id: number) => {
    setDetailOpen(true);
    try {
      const d = await stockCountService.get(id);
      setDetail(d);
      const map: Record<number, number | undefined> = {};
      (d.lines ?? []).forEach((l) => {
        map[l.id] = l.actualQty == null ? undefined : Number(l.actualQty);
      });
      setActualMap(map);
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submitCreate = async () => {
    const values = await createForm.validateFields();
    setSaving(true);
    try {
      const body: CreateStockCountRequest = {
        warehouseId: values.warehouseId,
        scopeLocationId: values.scopeLocationId ?? undefined,
        scopeItemId: values.scopeItemId ?? undefined,
        remark: values.remark,
      };
      await stockCountService.create(body);
      message.success('盘点单已创建');
      setCreateOpen(false);
      createForm.resetFields();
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

  const saveLine = async (line: StockCountLineVO) => {
    if (!detail) return;
    const value = actualMap[line.id];
    if (value == null || Number.isNaN(Number(value))) {
      message.warning('请输入实盘数');
      return;
    }
    try {
      const updated = await stockCountService.updateLine(detail.id, line.id, {
        actualQty: Number(value),
      });
      mergeDetail(updated);
      message.success('已保存');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const submitAddLine = async () => {
    if (!detail) return;
    const v = await addForm.validateFields();
    try {
      const updated = await stockCountService.addLine(detail.id, {
        locationId: v.locationId,
        itemId: v.itemId,
        actualQty: v.actualQty,
        remark: v.remark,
      });
      mergeDetail(updated);
      addForm.resetFields();
      message.success('已补录');
      actionRef.current?.reload();
    } catch {
      /* 拦截器已提示 */
    }
  };

  const columns: ProColumns<StockCountVO>[] = [
    { title: '盘点单号', dataIndex: 'countNo', width: 190 },
    { title: '仓库 ID', dataIndex: 'warehouseId', width: 100, hideInSearch: true },
    {
      title: '盘点范围',
      key: 'scope',
      width: 180,
      hideInSearch: true,
      render: (_, row) =>
        row.scopeLocationId || row.scopeItemId
          ? `库位 ${row.scopeLocationId ?? '全仓'} / 货品 ${row.scopeItemId ?? '全品'}`
          : '全仓全品',
    },
    {
      title: '状态',
      dataIndex: 'status',
      width: 110,
      valueType: 'select',
      fieldProps: {
        options: Object.entries(COUNT_STATUS_LABEL).map(([value, { text }]) => ({
          value,
          label: text,
        })),
      },
      render: (_, row) => {
        const m = COUNT_STATUS_LABEL[row.status] ?? { text: row.status, color: 'default' };
        return <Tag color={m.color}>{m.text}</Tag>;
      },
    },
    { title: '备注', dataIndex: 'remark', width: 180, hideInSearch: true, ellipsis: true },
    {
      title: '操作',
      valueType: 'option',
      width: 240,
      render: (_, row) => {
        const actions: ReactNode[] = [
          <Button key="detail" type="link" size="small" onClick={() => void openDetail(row.id)}>
            详情
          </Button>,
        ];
        if (row.status === 'DRAFT') {
          if (access.canRead(STOCK_COUNT_PERMS.start)) {
            actions.push(
              <Button
                key="start"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.start(row.id), '盘点已开始')}
              >
                开始
              </Button>,
            );
          }
          if (access.canRead(STOCK_COUNT_PERMS.cancel)) {
            actions.push(
              <Button
                key="cancel"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.cancel(row.id), '盘点已取消')}
              >
                取消
              </Button>,
            );
          }
        } else if (row.status === 'COUNTING') {
          if (access.canRead(STOCK_COUNT_PERMS.submit)) {
            actions.push(
              <Button
                key="submit"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.submit(row.id), '盘点已提交')}
              >
                提交
              </Button>,
            );
          }
          if (access.canRead(STOCK_COUNT_PERMS.cancel)) {
            actions.push(
              <Button
                key="cancel"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.cancel(row.id), '盘点已取消')}
              >
                取消
              </Button>,
            );
          }
        } else if (row.status === 'SUBMITTED') {
          if (access.canRead(STOCK_COUNT_PERMS.adjust)) {
            actions.push(
              <Button
                key="adjust"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.adjust(row.id), '差异已调整')}
              >
                调整
              </Button>,
            );
          }
          if (access.canRead(STOCK_COUNT_PERMS.close)) {
            actions.push(
              <Button
                key="close"
                type="link"
                size="small"
                onClick={() => void runAction(() => stockCountService.close(row.id), '盘点已关闭')}
              >
                关闭
              </Button>,
            );
          }
        }
        return actions;
      },
    },
  ];

  const lineColumns = [
    { title: '行号', dataIndex: 'lineNo', width: 60 },
    { title: '库位 ID', dataIndex: 'locationId', width: 80 },
    { title: '货品 ID', dataIndex: 'itemId', width: 80 },
    { title: '账面数', dataIndex: 'bookQty', width: 80 },
    {
      title: '实盘数',
      key: 'actualQty',
      width: 110,
      render: (_: unknown, line: StockCountLineVO) => (
        <InputNumber
          size="small"
          min={0}
          style={{ width: 90 }}
          disabled={!detail || detail.status !== 'COUNTING' || !canUpdate}
          value={actualMap[line.id]}
          onChange={(v) =>
            setActualMap((prev) => ({ ...prev, [line.id]: v == null ? undefined : Number(v) }))
          }
        />
      ),
    },
    {
      title: '差异',
      dataIndex: 'diffQty',
      width: 80,
      render: (_: unknown, line: StockCountLineVO) =>
        line.diffQty == null ? '—' : line.diffQty,
    },
    { title: '备注', dataIndex: 'remark', width: 120, ellipsis: true },
    {
      title: '操作',
      key: 'lineAction',
      width: 80,
      render: (_: unknown, line: StockCountLineVO) =>
        detail?.status === 'COUNTING' && canUpdate ? (
          <Button type="link" size="small" onClick={() => void saveLine(line)}>
            保存
          </Button>
        ) : (
          '—'
        ),
    },
  ];

  return (
    <>
      <ProTable<StockCountVO>
        headerTitle="盘点单列表"
        actionRef={actionRef as never}
        rowKey="id"
        columns={columns}
        search={{ labelWidth: 'auto' }}
        request={async (params) => {
          const res = await stockCountService.list({
            pageNum: params.current,
            pageSize: params.pageSize,
            keyword: (params.countNo as string | undefined) || undefined,
            status: (params.status as string | undefined) || undefined,
          });
          return { data: res?.records ?? [], total: res?.total ?? 0, success: true };
        }}
        pagination={{ defaultPageSize: 20, showSizeChanger: true }}
        toolBarRender={() => {
          const tools: ReactNode[] = [];
          if (access.canRead(STOCK_COUNT_PERMS.create)) {
            tools.push(
              <Button key="create" type="primary" onClick={() => setCreateOpen(true)}>
                新建盘点
              </Button>,
            );
          }
          return tools;
        }}
      />

      <Drawer
        title="新建盘点"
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
        <Form form={createForm} name="stockCountCreateForm" layout="vertical" preserve={false}>
          <Form.Item
            name="warehouseId"
            label="仓库 ID"
            rules={[{ required: true, message: '请填写仓库 ID' }]}
          >
            <InputNumber min={1} style={{ width: '100%' }} />
          </Form.Item>
          <Form.Item name="scopeLocationId" label="库位范围 ID">
            <InputNumber min={1} style={{ width: '100%' }} placeholder="选填，不填=全仓" />
          </Form.Item>
          <Form.Item name="scopeItemId" label="货品范围 ID">
            <InputNumber min={1} style={{ width: '100%' }} placeholder="选填，不填=全品" />
          </Form.Item>
          <Form.Item name="remark" label="备注">
            <Input placeholder="选填，如 月度盘点" maxLength={500} />
          </Form.Item>
        </Form>
      </Drawer>

      <Drawer
        title="盘点单详情"
        width={900}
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
                { key: 'no', label: '盘点单号', children: detail.countNo },
                {
                  key: 'status',
                  label: '状态',
                  children: (
                    <Tag color={(COUNT_STATUS_LABEL[detail.status] ?? { color: 'default' }).color}>
                      {(COUNT_STATUS_LABEL[detail.status] ?? { text: detail.status }).text}
                    </Tag>
                  ),
                },
                { key: 'wh', label: '仓库 ID', children: detail.warehouseId },
                { key: 'remark', label: '备注', children: detail.remark ?? '—' },
              ]}
            />
            <Table<StockCountLineVO>
              rowKey="id"
              size="small"
              pagination={false}
              style={{ marginTop: 12 }}
              dataSource={detail.lines ?? []}
              columns={lineColumns}
            />
            {detail.status === 'COUNTING' && canUpdate ? (
              <Form
                form={addForm}
                name="stockCountAddLineForm"
                layout="vertical"
                preserve={false}
                style={{ marginTop: 16 }}
              >
                <Space align="start" wrap size={12}>
                  <Form.Item
                    name="locationId"
                    label="补录库位 ID"
                    rules={[{ required: true, message: '必填' }]}
                  >
                    <InputNumber min={1} style={{ width: 120 }} />
                  </Form.Item>
                  <Form.Item name="itemId" label="补录货品 ID">
                    <InputNumber min={1} style={{ width: 120 }} />
                  </Form.Item>
                  <Form.Item name="actualQty" label="补录实盘数">
                    <InputNumber min={0} style={{ width: 120 }} />
                  </Form.Item>
                  <Form.Item name="remark" label="补录备注">
                    <Input style={{ width: 140 }} maxLength={255} />
                  </Form.Item>
                  <Form.Item label=" ">
                    <Button type="dashed" onClick={() => void submitAddLine()}>
                      补录行
                    </Button>
                  </Form.Item>
                </Space>
              </Form>
            ) : null}
          </>
        ) : null}
      </Drawer>
    </>
  );
}
