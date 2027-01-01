/**
 * Lumen Admin — 跟踪 service (Iteration 4.23).
 *
 * 后端：`lumen-tracking` 的 `TrackingController`（`/api/v1/tracking`）。
 * 本迭代给后端补了 `GET /tracking/events?orderId=&pipelineStatus=`（T1）：
 * 此前只有 `GET /events/{id}` 与按委托单的时间线，管理端列表页没有数据源。
 *
 * 事件入站（`POST /events`）：4.62 起管理端支持 `tracking:ingest` 手工补录
 * （`sourceType` 缺省 `MANUAL`，`requestId` 幂等）；列表/详情/时间线只读。
 *
 * 权限（V49）：`tracking:view`（列表/详情/时间线）、`tracking:ingest`（手工入站）。
 */

import { request } from '@/services/request';

/** `TrackingDtos.EventView` 镜像（含 4.23 追加的 `discardedReason`）。 */
export interface TrackingEventView {
  id: number;
  eventNo: string;
  orderId?: number;
  businessKey?: string;
  rawType?: string;
  eventType?: string;
  eventTime?: string;
  pipelineStatus?: string;
  mileCode?: string;
  description?: string;
  discardedReason?: string;
}

/** 4.62 手工入站（`TrackingDtos.IngestRequest` 镜像）. */
export interface TrackingIngestPayload {
  requestId: string;
  sourceType?: string;
  sourceEventId?: string;
  orderId?: number;
  bookingId?: number;
  containerNo?: string;
  rawType: string;
  eventTime: string;
  description?: string;
  payloadJson?: string;
}

/** 4.62 手工入站常用原始事件类型（默认字典可识别）. */
export const TRACKING_RAW_TYPE_OPTIONS = [
  { value: 'SHIPPED', label: 'SHIPPED 已装船' },
  { value: 'IN_TRANSIT', label: 'IN_TRANSIT 在途' },
  { value: 'ARRIVED', label: 'ARRIVED 已到港' },
  { value: 'CLEARED', label: 'CLEARED 放行' },
  { value: 'DELIVERING', label: 'DELIVERING 派送' },
  { value: 'SIGNED', label: 'SIGNED 签收' },
];

/** 列表过滤条件。 */
export interface TrackingEventQuery {
  orderId?: number;
  pipelineStatus?: string;
}

/** 去掉空值与空白串，避免后端把空串当过滤条件。 */
function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

export const trackingService = {
  /** GET /tracking/events — 全量列表（后端无分页信封）。 */
  listEvents: (query: TrackingEventQuery = {}) =>
    request.get('/tracking/events', {
      params: clean({ orderId: query.orderId, pipelineStatus: query.pipelineStatus }),
    }) as unknown as Promise<TrackingEventView[]>,

  /** GET /tracking/events/export — 按当前筛选导出 xlsx / pdf（4.34）。 */
  exportEvents: (format: 'xlsx' | 'pdf', query: TrackingEventQuery = {}) =>
    request.get('/tracking/events/export', {
      params: clean({ orderId: query.orderId, pipelineStatus: query.pipelineStatus, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /tracking/events/{id}。 */
  getEvent: (id: number) =>
    request.get(`/tracking/events/${id}`) as unknown as Promise<TrackingEventView>,

  /** GET /tracking/orders/{orderId}/timeline — 按事件时间升序。 */
  timeline: (orderId: number) =>
    request.get(`/tracking/orders/${orderId}/timeline`) as unknown as Promise<TrackingEventView[]>,

  /** POST /tracking/events — 手工入站（4.62；`requestId` 幂等，`sourceType` 可省略 → MANUAL）。 */
  ingestEvent: (payload: TrackingIngestPayload) =>
    request.post('/tracking/events', payload) as unknown as Promise<TrackingEventView>,
};
