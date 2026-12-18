/**
 * Lumen Admin — 枢纽 / 装卸资源管理台（Iteration 4.27；4.42 扩展 CRUD）.
 *
 * <p>4.42 后端补齐 hub/resource 的 create/update/delete 与全量资源列表（V56 seed 两个维护权限），
 * 所以本页：
 * <ul>
 *   <li>资源区用 `listResources({hubId,status})` 显示**全量**资源（含占用中），可筛全部/空闲/已占用；</li>
 *   <li>枢纽区与资源区都有新建/编辑/删除表单，按 `handling:hub:manage` / `handling:resource:manage` 守卫；</li>
 *   <li>占用/释放仍由后端 CAS 原子更新，冲突用 RESOURCE_CONFLICT 兜底，前端不预判状态；</li>
 *   <li>状态与占用方不进表单——只能由 occupy/release 改动，避免绕过 CAS。</li>
 * </ul>
 */

import { App, Button, Card, Descriptions, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useEffect, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { handlingService } from '@/services/handling/handling';
import type {
  HubUpsertPayload,
  HubView,
  OccupyPayload,
  ResourceQuery,
  ResourceUpsertPayload,
  ResourceView,
} from '@/services/handling/handling';

const HUB_TYPE_LABEL: Record<string, string> = {
  SEA: '海运',
  AIR: '空运',
  ROAD: '公路',
  RAIL: '铁路',
  INLAND: '内河',
  YARD: '堆场',
  DOCK: '月台',
};
const HUB_STATUS_LABEL: Record<string, string> = {
  ACTIVE: '启用',
  AVAILABLE: '可用',
  INACTIVE: '停用',
  MAINTENANCE: '维护中',
  NORMAL: '正常',
};
const RESOURCE_TYPE_LABEL: Record<string, string> = {
  FORKLIFT: '叉车',
  TRUCK: '卡车',
  CRANE: '吊机',
  WAREHOUSE: '仓库',
  DOCK: '泊位',
  YARD: '堆场',
  EQUIPMENT: '设备',
};
const RES_STATUS_LABEL: Record<string, string> = {
  IDLE: '空闲',
  OCCUPIED: '已占用',
  MAINTENANCE: '维护中',
};

type FormKind = 'hub' | 'resource';

export default function ResourceConsolePage() {
  const access = useAccess();
  const { message } = App.useApp();

  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [hubs, setHubs] = useState<HubView[]>([]);
  const [selectedHubId, setSelectedHubId] = useState<number | undefined>(undefined);
  const [resourceStatus, setResourceStatus] = useState<string | undefined>(undefined);
  const [resources, setResources] = useState<ResourceView[]>([]);
  const [hubLoading, setHubLoading] = useState(false);
  const [resLoading, setResLoading] = useState(false);

  const [occupyTarget, setOccupyTarget] = useState<ResourceView | null>(null);
  const [occupying, setOccupying] = useState(false);
  const [form] = Form.useForm<OccupyPayload>();

  // 枢纽/资源维护共用一个 Modal，避免同时出现多个「保存」按钮
  const [formKind, setFormKind] = useState<FormKind | null>(null);
  const [editingId, setEditingId] = useState<number | null>(null);
  const [saving, setSaving] = useState(false);
  const [hubForm] = Form.useForm<HubUpsertPayload>();
  const [resForm] = Form.useForm<ResourceUpsertPayload>();

  const loadHubs = async () => {
    setHubLoading(true);
    try {
      setHubs(await (onlyAvailable
        ? handlingService.availableHubs()
        : handlingService.hubs()));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setHubLoading(false);
    }
  };

  const loadResources = async (hubId = selectedHubId, status = resourceStatus) => {
    const query: ResourceQuery = {};
    if (hubId !== undefined) query.hubId = hubId;
    if (status) query.status = status;
    setResLoading(true);
    try {
      setResources(await handlingService.listResources(query));
    } catch {
      /* 拦截器已提示 */
    } finally {
      setResLoading(false);
    }
  };

  useEffect(() => {
    void loadHubs();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [onlyAvailable]);

  useEffect(() => {
    void loadResources(selectedHubId, resourceStatus);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedHubId, resourceStatus]);

  const onOccupy = async () => {
    if (!occupyTarget) return;
    const values = await form.validateFields();
    setOccupying(true);
    try {
      await handlingService.occupyResource({
        resourceId: occupyTarget.id,
        occupiedBy: values.occupiedBy,
        requestId: values.requestId,
      });
      message.success('资源已占用');
      setOccupyTarget(null);
      form.resetFields();
      await loadResources();
    } catch {
      /* 拦截器已提示（含 RESOURCE_CONFLICT） */
    } finally {
      setOccupying(false);
    }
  };

  const onRelease = async (row: ResourceView) => {
    try {
      await handlingService.releaseResource(row.id);
      message.success('资源已释放');
      await loadResources();
    } catch {
      /* 拦截器已提示（含 RESOURCE_CONFLICT） */
    }
  };

  const openForm = (kind: FormKind, row?: HubView | ResourceView) => {
    setFormKind(kind);
    setEditingId(row?.id ?? null);
    if (kind === 'hub') {
      const h = row as HubView | undefined;
      hubForm.setFieldsValue(h
        ? { hubName: h.hubName, hubType: h.hubType, country: h.country, region: h.region,
            address: h.address, capacity: h.capacity, hubStatus: h.hubStatus }
        : { hubNo: undefined, hubName: undefined });
    } else {
      const r = row as ResourceView | undefined;
      resForm.setFieldsValue(r
        ? { resourceType: r.resourceType, capacity: r.capacity, transitHubId: r.transitHubId, remark: r.remark }
        : { resourceNo: undefined, resourceType: undefined });
    }
  };

  const submitForm = async () => {
    setSaving(true);
    try {
      if (formKind === 'hub') {
        const values = await hubForm.validateFields();
        if (editingId !== null) await handlingService.updateHub(editingId, values);
        else await handlingService.createHub(values);
        message.success('枢纽已保存');
        await loadHubs();
      } else if (formKind === 'resource') {
        const values = await resForm.validateFields();
        if (editingId !== null) await handlingService.updateResource(editingId, values);
        else await handlingService.createResource(values);
        message.success('资源已保存');
        await loadResources();
      }
      setFormKind(null);
      setEditingId(null);
      hubForm.resetFields();
      resForm.resetFields();
    } catch {
      /* 表单校验失败或拦截器已提示 */
    } finally {
      setSaving(false);
    }
  };

  const onDeleteHub = async (row: HubView) => {
    try {
      await handlingService.deleteHub(row.id);
      message.success('枢纽已删除');
      await loadHubs();
    } catch {
      /* 拦截器已提示（含 HUB_IN_USE） */
    }
  };

  const onDeleteResource = async (row: ResourceView) => {
    try {
      await handlingService.deleteResource(row.id);
      message.success('资源已删除');
      await loadResources();
    } catch {
      /* 拦截器已提示（含 RESOURCE_IN_USE） */
    }
  };

  const canDispatch = access.canRead('handling:resource');
  const canManageHub = access.canRead('handling:hub:manage');
  const canManageResource = access.canRead('handling:resource:manage');

  const hubColumns: ColumnsType<HubView> = [
    { title: '枢纽编号', dataIndex: 'hubNo', width: 130 },
    { title: '名称', dataIndex: 'hubName', width: 160 },
    {
      title: '类型',
      dataIndex: 'hubType',
      width: 90,
      render: (v: string) => HUB_TYPE_LABEL[v] ?? v ?? '—',
    },
    { title: '国家 / 区域', width: 130, render: (_, r) => `${r.country ?? '—'} / ${r.region ?? '—'}` },
    { title: '地址', dataIndex: 'address', width: 180, render: (v: string) => v ?? '—' },
    { title: '容量', dataIndex: 'capacity', width: 90, render: (v: number) => v ?? '—' },
    {
      title: '状态',
      dataIndex: 'hubStatus',
      width: 100,
      render: (v: string) => <Tag color="blue">{HUB_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
    },
    {
      title: '操作',
      width: canManageHub ? 220 : 100,
      render: (_, r) => (
        <Space>
          <Button type="link" onClick={() => setSelectedHubId(r.id)}>
            查看资源
          </Button>
          {canManageHub && (
            <>
              <Button type="link" onClick={() => openForm('hub', r)}>编辑枢纽</Button>
              <Popconfirm title="确认删除该枢纽？" onConfirm={() => void onDeleteHub(r)}>
                <Button type="link" danger>删除枢纽</Button>
              </Popconfirm>
            </>
          )}
        </Space>
      ),
    },
  ];

  const resourceColumns: ColumnsType<ResourceView> = [
    { title: '资源编号', dataIndex: 'resourceNo', width: 130 },
    {
      title: '类型',
      dataIndex: 'resourceType',
      width: 100,
      render: (v: string) => RESOURCE_TYPE_LABEL[v] ?? v ?? '—',
    },
    { title: '容量', dataIndex: 'capacity', width: 90, render: (v: number) => v ?? '—' },
    {
      title: '状态',
      dataIndex: 'resStatus',
      width: 100,
      render: (v: string) => (
        <Tag color={v === 'OCCUPIED' ? 'orange' : 'green'}>{RES_STATUS_LABEL[v] ?? v ?? '—'}</Tag>
      ),
    },
    { title: '占用方', dataIndex: 'occupiedBy', width: 120, render: (v: string) => v ?? '—' },
    { title: '备注', dataIndex: 'remark', width: 160, render: (v: string) => v ?? '—' },
    ...(canDispatch || canManageResource
      ? [
          {
            title: '操作',
            width: 200,
            render: (_, r: ResourceView) => (
              <Space>
                {canDispatch && (
                  <>
                    <Button type="link" onClick={() => setOccupyTarget(r)}>占用</Button>
                    <Button type="link" danger onClick={() => void onRelease(r)}>释放</Button>
                  </>
                )}
                {canManageResource && (
                  <>
                    <Button type="link" onClick={() => openForm('resource', r)}>编辑</Button>
                    <Popconfirm title="确认删除该资源？" onConfirm={() => void onDeleteResource(r)}>
                      <Button type="link" danger>删除</Button>
                    </Popconfirm>
                  </>
                )}
              </Space>
            ),
          } as ColumnsType<ResourceView>[number],
        ]
      : []),
  ];

  return (
    <div>
      <Card
        title="转运枢纽"
        style={{ marginBottom: 16 }}
        extra={
          <Space>
            {canManageHub && (
              <Button type="primary" onClick={() => openForm('hub')}>新建枢纽</Button>
            )}
            <Button type={onlyAvailable ? 'primary' : 'default'} onClick={() => setOnlyAvailable((v) => !v)}>
              {onlyAvailable ? '只看可用枢纽' : '显示全部枢纽'}
            </Button>
          </Space>
        }
      >
        <Table<HubView>
          rowKey="id"
          size="small"
          loading={hubLoading}
          columns={hubColumns}
          dataSource={hubs}
          pagination={false}
          rowClassName={(r) => (r.id === selectedHubId ? 'ant-table-row-selected' : '')}
          onRow={(r) => ({ onClick: () => setSelectedHubId(r.id) })}
        />
      </Card>

      <Card
        title="装卸资源"
        extra={
          <Space>
            <Button
              type={resourceStatus === undefined ? 'primary' : 'default'}
              onClick={() => setResourceStatus(undefined)}
            >
              全部
            </Button>
            <Button
              type={resourceStatus === 'IDLE' ? 'primary' : 'default'}
              onClick={() => setResourceStatus('IDLE')}
            >
              空闲
            </Button>
            <Button
              type={resourceStatus === 'OCCUPIED' ? 'primary' : 'default'}
              onClick={() => setResourceStatus('OCCUPIED')}
            >
              已占用
            </Button>
            {selectedHubId && (
              <Button type="link" onClick={() => setSelectedHubId(undefined)}>清除枢纽筛选</Button>
            )}
            {canManageResource && (
              <Button type="primary" onClick={() => openForm('resource')}>新建资源</Button>
            )}
          </Space>
        }
      >
        {selectedHubId && (
          <Descriptions size="small" column={3} style={{ marginBottom: 12 }}>
            <Descriptions.Item label="已选枢纽 ID">{selectedHubId}</Descriptions.Item>
          </Descriptions>
        )}
        <Table<ResourceView>
          rowKey="id"
          size="small"
          loading={resLoading}
          columns={resourceColumns}
          dataSource={resources}
          pagination={false}
          locale={{ emptyText: '暂无资源' }}
        />
      </Card>

      <Modal
        open={occupyTarget != null}
        title={`占用资源 ${occupyTarget?.resourceNo ?? ''}`}
        okText="确认"
        cancelText="取消"
        confirmLoading={occupying}
        onCancel={() => setOccupyTarget(null)}
        onOk={() => void onOccupy()}
      >
        {/* name 前缀避开与其他 Modal 表单 id 冲突；标签不与其他表单重名。 */}
        <Form form={form} name="resourceOccupyForm" layout="vertical" preserve={false}>
          <Form.Item name="occupiedBy" label="占用方" rules={[{ required: true, message: '请填写占用方' }]}>
            <Input placeholder="操作员 / 任务号" />
          </Form.Item>
          <Form.Item name="requestId" label="请求 ID">
            <Input placeholder="可选，幂等键" />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        open={formKind !== null}
        title={formKind === 'hub'
          ? (editingId !== null ? '编辑枢纽' : '新建枢纽')
          : (editingId !== null ? '编辑资源' : '新建资源')}
        okText="保存"
        cancelText="取消"
        confirmLoading={saving}
        onCancel={() => setFormKind(null)}
        onOk={() => void submitForm()}
        destroyOnClose
      >
        {formKind === 'hub' && (
          <Form form={hubForm} name="handlingHubForm" layout="vertical" preserve={false}>
            {editingId === null && (
              <Form.Item name="hubNo" label="枢纽编号" rules={[{ required: true, message: '请填写枢纽编号' }]}>
                <Input placeholder="如 HUB-YARD-02" />
              </Form.Item>
            )}
            <Form.Item name="hubName" label="枢纽名称" rules={[{ required: true, message: '请填写枢纽名称' }]}>
              <Input />
            </Form.Item>
            <Form.Item name="hubType" label="枢纽类型">
              <Select
                allowClear
                options={Object.entries(HUB_TYPE_LABEL).map(([value, label]) => ({ value, label }))}
              />
            </Form.Item>
            <Form.Item name="country" label="国家"><Input /></Form.Item>
            <Form.Item name="region" label="区域"><Input /></Form.Item>
            <Form.Item name="address" label="地址"><Input /></Form.Item>
            <Form.Item name="capacity" label="容量"><InputNumber style={{ width: '100%' }} min={0} /></Form.Item>
            <Form.Item name="hubStatus" label="状态">
              <Select
                allowClear
                options={Object.entries(HUB_STATUS_LABEL).map(([value, label]) => ({ value, label }))}
              />
            </Form.Item>
          </Form>
        )}
        {formKind === 'resource' && (
          <Form form={resForm} name="handlingResourceForm" layout="vertical" preserve={false}>
            {editingId === null && (
              <Form.Item name="resourceNo" label="资源编号" rules={[{ required: true, message: '请填写资源编号' }]}>
                <Input placeholder="如 RES-DOCK-2" />
              </Form.Item>
            )}
            <Form.Item name="resourceType" label="资源类型" rules={[{ required: true, message: '请填写资源类型' }]}>
              <Input placeholder="如 FORKLIFT / DOCK / EQUIPMENT" />
            </Form.Item>
            <Form.Item name="capacity" label="容量"><InputNumber style={{ width: '100%' }} min={0} /></Form.Item>
            <Form.Item name="transitHubId" label="所属枢纽">
              <Select
                allowClear
                options={hubs.map((h) => ({ value: h.id, label: `${h.hubNo ?? ''} ${h.hubName ?? ''}`.trim() }))}
              />
            </Form.Item>
            <Form.Item name="remark" label="备注"><Input.TextArea rows={2} /></Form.Item>
          </Form>
        )}
      </Modal>
    </div>
  );
}
