/**
 * Lumen Admin — 枢纽 / 装卸资源管理台（Iteration 4.27）.
 *
 * <p>后端能力边界：只有 hubs 列表/可用、available resources（按 hub 筛空闲）、
 * occupy / release 五个端点（V52 已 seed 权限 handling:view / handling:resource）。
 * 没有 hub/resource 的 CRUD、没有「全部资源」列表——所以本页：
 * <ul>
 *   <li>枢纽区只读（全部 / 可用切换），点行联动资源区；</li>
 *   <li>资源区只显示按 hub 筛出的**空闲**资源（后端 availableByHub 语义）；</li>
 *   <li>占用/释放由后端原子更新，冲突用 RESOURCE_CONFLICT 兜底，前端不预判状态。</li>
 * </ul>
 */

import { App, Button, Card, Descriptions, Form, Input, InputNumber, Modal, Space, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useEffect, useState } from 'react';

import { useAccess } from '@/hooks/useAccess';
import { handlingService } from '@/services/handling/handling';
import type { HubView, OccupyPayload, ResourceView } from '@/services/handling/handling';

const HUB_TYPE_LABEL: Record<string, string> = {
  SEA: '海运',
  AIR: '空运',
  ROAD: '公路',
  RAIL: '铁路',
  INLAND: '内河',
};
const HUB_STATUS_LABEL: Record<string, string> = {
  ACTIVE: '启用',
  AVAILABLE: '可用',
  INACTIVE: '停用',
  MAINTENANCE: '维护中',
};
const RESOURCE_TYPE_LABEL: Record<string, string> = {
  FORKLIFT: '叉车',
  TRUCK: '卡车',
  CRANE: '吊机',
  WAREHOUSE: '仓库',
  DOCK: '泊位',
  YARD: '堆场',
};
const RES_STATUS_LABEL: Record<string, string> = {
  IDLE: '空闲',
  OCCUPIED: '已占用',
  MAINTENANCE: '维护中',
};

export default function ResourceConsolePage() {
  const access = useAccess();
  const { message } = App.useApp();

  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [hubs, setHubs] = useState<HubView[]>([]);
  const [selectedHubId, setSelectedHubId] = useState<number | undefined>(undefined);
  const [resources, setResources] = useState<ResourceView[]>([]);
  const [hubLoading, setHubLoading] = useState(false);
  const [resLoading, setResLoading] = useState(false);

  const [occupyTarget, setOccupyTarget] = useState<ResourceView | null>(null);
  const [occupying, setOccupying] = useState(false);
  const [form] = Form.useForm<OccupyPayload>();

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

  const loadResources = async (hubId?: number) => {
    setResLoading(true);
    try {
      setResources(await handlingService.availableResources(hubId));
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
    void loadResources(selectedHubId);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedHubId]);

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
      await loadResources(selectedHubId);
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
      await loadResources(selectedHubId);
    } catch {
      /* 拦截器已提示（含 RESOURCE_CONFLICT） */
    }
  };

  const canDispatch = access.canRead('handling:resource');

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
      width: 100,
      render: (_, r) => (
        <Button type="link" onClick={() => setSelectedHubId(r.id)}>
          查看资源
        </Button>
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
      render: (v: string) => <Tag color="green">{RES_STATUS_LABEL[v] ?? v ?? '—'}</Tag>,
    },
    { title: '占用方', dataIndex: 'occupiedBy', width: 120, render: (v: string) => v ?? '—' },
    { title: '备注', dataIndex: 'remark', width: 160, render: (v: string) => v ?? '—' },
    ...(canDispatch
      ? [
          {
            title: '操作',
            width: 130,
            render: (_, r: ResourceView) => (
              <Space>
                <Button type="link" onClick={() => setOccupyTarget(r)}>
                  占用
                </Button>
                <Button type="link" danger onClick={() => void onRelease(r)}>
                  释放
                </Button>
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
          <Button type={onlyAvailable ? 'primary' : 'default'} onClick={() => setOnlyAvailable((v) => !v)}>
            {onlyAvailable ? '只看可用枢纽' : '显示全部枢纽'}
          </Button>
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
        title="装卸资源（空闲）"
        extra={
          selectedHubId ? (
            <Button type="link" onClick={() => setSelectedHubId(undefined)}>
              清除枢纽筛选
            </Button>
          ) : undefined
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
          locale={{ emptyText: '暂无空闲资源' }}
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
    </div>
  );
}
