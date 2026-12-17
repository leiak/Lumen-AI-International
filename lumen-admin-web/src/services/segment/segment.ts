/**
 * Lumen Admin — 多式联运段 service (Iteration 4.24).
 *
 * 后端：`lumen-segment` 的 `SegmentController`（`/api/v1/segments`）。
 * 本迭代 T1 补了 `GET /segments?status=&orderId=&mode=`（此前只有按委托单查）。
 *
 * 权限（V51）：`segment:create|view|advance|handover|cancel`。
 */

import { request } from '@/services/request';

/** `SegmentDtos.View` 镜像。 */
export interface SegmentView {
  id: number;
  segmentNoLabel?: string;
  orderId?: number;
  segmentNo?: number;
  segmentMode?: string;
  originId?: number;
  destId?: number;
  carrierId?: number;
  etd?: string;
  eta?: string;
  segmentStatus: string;
  handoverEventId?: number;
  requestId?: string;
  remark?: string;
}

/** `SegmentDtos.HandoverView` 镜像。 */
export interface HandoverView {
  id: number;
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  handoverType?: string;
  eventTime?: string;
  location?: string;
  quantity?: number;
  docNo?: string;
  exceptionFlag?: number;
  responsibilityParty?: string;
  requestId?: string;
  remark?: string;
}

/** `SegmentDtos.OverallView` 镜像。 */
export interface OverallView {
  orderId: number;
  overallStatus?: string;
  totalSegments?: number;
  deliveredSegments?: number;
  exceptionSegments?: number;
  segments?: SegmentView[];
}

/** `SegmentDtos.TraceView` 镜像。 */
export interface TraceView {
  handoverId: number;
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  responsibilityParty?: string;
  chain?: string[];
}

export interface SegmentCreatePayload {
  orderId?: number;
  segmentNo?: number;
  segmentMode?: string;
  originId?: number;
  destId?: number;
  carrierId?: number;
  etd?: string;
  eta?: string;
  requestId?: string;
  remark?: string;
}

export interface SegmentAdvancePayload {
  action: string;
  reason?: string;
  requestId?: string;
}

export interface HandoverPayload {
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  handoverType?: string;
  eventTime?: string;
  location?: string;
  quantity?: number;
  docNo?: string;
  exceptionFlag?: number;
  responsibilityParty?: string;
  requestId?: string;
  remark?: string;
}

export interface SegmentQuery {
  status?: string;
  orderId?: number;
  mode?: string;
}

function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

export const segmentService = {
  /** GET /segments — 全量列表（后端无分页信封）。 */
  list: (query: SegmentQuery = {}) =>
    request.get('/segments', {
      params: clean({ status: query.status, orderId: query.orderId, mode: query.mode }),
    }) as unknown as Promise<SegmentView[]>,

  /** GET /segments/export — 按当前筛选导出 xlsx / pdf（4.32）。 */
  export: (format: 'xlsx' | 'pdf', query: SegmentQuery = {}) =>
    request.get('/segments/export', {
      params: clean({ status: query.status, orderId: query.orderId, mode: query.mode, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /segments/{id}。 */
  get: (id: number) =>
    request.get(`/segments/${id}`) as unknown as Promise<SegmentView>,

  /** POST /segments — 建段（落 PENDING）。 */
  create: (payload: SegmentCreatePayload) =>
    request.post('/segments', payload) as unknown as Promise<SegmentView>,

  /** POST /segments/{id}/advance — 转移名走 action。 */
  advance: (id: number, payload: SegmentAdvancePayload) =>
    request.post(`/segments/${id}/advance`, payload) as unknown as Promise<SegmentView>,

  /** POST /segments/{id}/cancel — 后端 Map 取 reason。 */
  cancel: (id: number, reason: string) =>
    request.post(`/segments/${id}/cancel`, { reason }) as unknown as Promise<SegmentView>,

  /** POST /segments/handovers — 段间交接登记。 */
  handover: (payload: HandoverPayload) =>
    request.post('/segments/handovers', payload) as unknown as Promise<HandoverView>,

  /** GET /segments/handovers/orders/{orderId}。 */
  handoversByOrder: (orderId: number) =>
    request.get(`/segments/handovers/orders/${orderId}`) as unknown as Promise<HandoverView[]>,

  /** GET /segments/orders/{orderId}/overall — 合并后的联运状态（只读派生）。 */
  overall: (orderId: number) =>
    request.get(`/segments/orders/${orderId}/overall`) as unknown as Promise<OverallView>,

  /** GET /segments/handovers/{id}/trace — 交接异常责任链。 */
  trace: (handoverId: number) =>
    request.get(`/segments/handovers/${handoverId}/trace`) as unknown as Promise<TraceView>,
};
