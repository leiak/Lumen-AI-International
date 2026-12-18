/**
 * Lumen Admin — 装卸/换装转运 service (Iteration 4.24).
 *
 * 后端：`lumen-handling` 的 `HandlingController`（`/api/v1/handling`）。
 * 本迭代 T1 补了 `GET /tasks` 与 `GET /orders`（后者此前无任何 GET）供管理端列表/详情取数。
 *
 * 动作接参：`AdvanceRequest(action,reason,requestId)`；
 * `exception` 收 Map 取 `reason`；`inspect` 收 Map 取 `inspectedBy`。
 * 权限（V52）：`handling:create|view|advance|order|resource`。
 */

import { request } from '@/services/request';

/** `HandlingDtos.TaskView` 镜像。 */
export interface TaskView {
  id: number;
  taskNo?: string;
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  transitHubId?: number;
  tsMode?: string;
  tsStatus: string;
  resourceId?: number;
  plannedAt?: string;
  actualAt?: string;
  requestId?: string;
  remark?: string;
}

/** `HandlingDtos.OrderView` 镜像。 */
export interface HandlingOrderView {
  id: number;
  handlingNo?: string;
  transshipmentTaskId?: number;
  workType?: string;
  resourceId?: number;
  handlerId?: number;
  hdStatus: string;
  startedAt?: string;
  completedAt?: string;
  remark?: string;
}

/** `HandlingDtos.HubView` 镜像。 */
export interface HubView {
  id: number;
  hubNo?: string;
  hubName?: string;
  hubType?: string;
  country?: string;
  region?: string;
  address?: string;
  capacity?: number;
  hubStatus?: string;
}

/** `HandlingDtos.ResourceView` 镜像（4.27 资源台）。 */
export interface ResourceView {
  id: number;
  resourceNo?: string;
  resourceType?: string;
  capacity?: number;
  transitHubId?: number;
  resStatus?: string;
  occupiedBy?: string;
  remark?: string;
}

/** `HandlingDtos.OccupyRequest` 镜像。 */
export interface OccupyPayload {
  resourceId: number;
  occupiedBy: string;
  requestId?: string;
}

/** `HandlingDtos.LoadStrategyView` 镜像。 */
export interface LoadStrategyView {
  taskId: number;
  strategy?: string;
  reason?: string;
}

export interface TaskCreatePayload {
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  transitHubId?: number;
  tsMode?: string;
  plannedAt?: string;
  requestId?: string;
  remark?: string;
}

export interface AdvancePayload {
  action: string;
  reason?: string;
  requestId?: string;
}

export interface OrderCreatePayload {
  transshipmentTaskId?: number;
  workType?: string;
  resourceId?: number;
  handlerId?: number;
  remark?: string;
}

export interface DisposePayload {
  inspectedBy?: number;
  result?: string;
  disposition?: string;
  remark?: string;
  items?: Array<{ sku?: string; processedQty?: number; disposition?: string }>;
}

export interface HandlingQuery {
  status?: string;
  orderId?: number;
  taskId?: number;
}

/** 4.42 枢纽新建/更新载荷；hubNo 仅新建可填。 */
export interface HubUpsertPayload {
  hubNo?: string;
  hubName?: string;
  hubType?: string;
  country?: string;
  region?: string;
  address?: string;
  capacity?: number;
  hubStatus?: string;
}

/** 4.42 资源新建/更新载荷；状态与占用方仍由 occupy/release 维护。 */
export interface ResourceUpsertPayload {
  resourceNo?: string;
  resourceType?: string;
  capacity?: number;
  transitHubId?: number;
  remark?: string;
}

/** 4.42 全量资源列表查询（status 可筛已占用，hubId 可筛枢纽）。 */
export interface ResourceQuery {
  hubId?: number;
  status?: string;
}

function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

export const handlingService = {
  /** GET /handling/tasks — 转运任务列表（本迭代补）。 */
  listTasks: (query: HandlingQuery = {}) =>
    request.get('/handling/tasks', {
      params: clean({ status: query.status, orderId: query.orderId }),
    }) as unknown as Promise<TaskView[]>,

  /** GET /handling/tasks/export — 按当前筛选导出 xlsx / pdf（4.32）。 */
  exportTasks: (format: 'xlsx' | 'pdf', query: HandlingQuery = {}) =>
    request.get('/handling/tasks/export', {
      params: clean({ status: query.status, orderId: query.orderId, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /handling/tasks/{id}。 */
  getTask: (id: number) =>
    request.get(`/handling/tasks/${id}`) as unknown as Promise<TaskView>,

  /** POST /handling/tasks。 */
  createTask: (payload: TaskCreatePayload) =>
    request.post('/handling/tasks', payload) as unknown as Promise<TaskView>,

  /** POST /handling/tasks/{id}/advance。 */
  advance: (id: number, payload: AdvancePayload) =>
    request.post(`/handling/tasks/${id}/advance`, payload) as unknown as Promise<TaskView>,

  /** GET /handling/tasks/{id}/strategy — 直装/暂存策略。 */
  strategy: (id: number) =>
    request.get(`/handling/tasks/${id}/strategy`) as unknown as Promise<LoadStrategyView>,

  /** GET /handling/orders — 装卸工单列表（本迭代补）。 */
  listOrders: (query: HandlingQuery = {}) =>
    request.get('/handling/orders', {
      params: clean({ status: query.status, taskId: query.taskId }),
    }) as unknown as Promise<HandlingOrderView[]>,

  /** POST /handling/orders。 */
  createOrder: (payload: OrderCreatePayload) =>
    request.post('/handling/orders', payload) as unknown as Promise<HandlingOrderView>,

  /** POST /handling/orders/{id}/start。 */
  startOrder: (id: number) =>
    request.post(`/handling/orders/${id}/start`) as unknown as Promise<HandlingOrderView>,

  /** POST /handling/orders/{id}/complete。 */
  completeOrder: (id: number) =>
    request.post(`/handling/orders/${id}/complete`) as unknown as Promise<HandlingOrderView>,

  /** POST /handling/orders/{id}/exception — 后端 Map 取 reason。 */
  exceptionOrder: (id: number, reason: string) =>
    request.post(`/handling/orders/${id}/exception`, { reason }) as unknown as Promise<HandlingOrderView>,

  /** GET /handling/hubs — 转运枢纽（新建任务抽屉下拉用）。 */
  hubs: () => request.get('/handling/hubs') as unknown as Promise<HubView[]>,

  /** GET /handling/hubs/available — 可用枢纽（4.27 资源台）。 */
  availableHubs: () =>
    request.get('/handling/hubs/available') as unknown as Promise<HubView[]>,

  /** GET /handling/resources/available?hubId= — 按枢纽筛空闲资源（4.27）。 */
  availableResources: (hubId?: number) =>
    request.get('/handling/resources/available', {
      params: clean({ hubId }),
    }) as unknown as Promise<ResourceView[]>,

  /** POST /handling/resources/occupy — 占用资源（4.27）。 */
  occupyResource: (payload: OccupyPayload) =>
    request.post('/handling/resources/occupy', payload) as unknown as Promise<ResourceView>,

  /** POST /handling/resources/{id}/release — 释放资源（4.27）。 */
  releaseResource: (id: number, requestId?: string) =>
    request.post(`/handling/resources/${id}/release`, {
      ...(requestId ? { requestId } : {}),
    }) as unknown as Promise<ResourceView>,

  // ---------------- 4.42 枢纽 / 资源 CRUD ----------------

  /** GET /handling/hubs/{id}。 */
  getHub: (id: number) =>
    request.get(`/handling/hubs/${id}`) as unknown as Promise<HubView>,

  /** POST /handling/hubs — 新建枢纽（handling:hub:manage）。 */
  createHub: (payload: HubUpsertPayload) =>
    request.post('/handling/hubs', payload) as unknown as Promise<HubView>,

  /** PUT /handling/hubs/{id} — 更新枢纽。 */
  updateHub: (id: number, payload: HubUpsertPayload) =>
    request.put(`/handling/hubs/${id}`, payload) as unknown as Promise<HubView>,

  /** DELETE /handling/hubs/{id} — 删除枢纽。 */
  deleteHub: (id: number) =>
    request.delete(`/handling/hubs/${id}`) as unknown as Promise<void>,

  /** GET /handling/resources — 全量资源列表（含占用中）。 */
  listResources: (query: ResourceQuery = {}) =>
    request.get('/handling/resources', {
      params: clean({ hubId: query.hubId, status: query.status }),
    }) as unknown as Promise<ResourceView[]>,

  /** GET /handling/resources/{id}。 */
  getResource: (id: number) =>
    request.get(`/handling/resources/${id}`) as unknown as Promise<ResourceView>,

  /** POST /handling/resources — 新建资源（handling:resource:manage）。 */
  createResource: (payload: ResourceUpsertPayload) =>
    request.post('/handling/resources', payload) as unknown as Promise<ResourceView>,

  /** PUT /handling/resources/{id} — 更新资源。 */
  updateResource: (id: number, payload: ResourceUpsertPayload) =>
    request.put(`/handling/resources/${id}`, payload) as unknown as Promise<ResourceView>,

  /** DELETE /handling/resources/{id} — 删除资源。 */
  deleteResource: (id: number) =>
    request.delete(`/handling/resources/${id}`) as unknown as Promise<void>,
};
