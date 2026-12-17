/**
 * Lumen Admin — 异常 service (Iteration 4.23).
 *
 * 后端：`lumen-tracking` 的 `ExceptionController`（`/api/v1/exceptions`）。
 * 本迭代给后端补了 `GET /exceptions?status=&severity=`（T1）。
 *
 * 后端动作接参口径（`Map<String,Object>`，非 DTO）：
 *   - `assign`   取 `assignee`（long）
 *   - `escalate` 取 `reason`
 *   - `ticket`   取 `ticketNo`
 *   - `resolve`  取 `solution`
 *   - `reopen`   取 `reason`
 *   - `close`    无请求体
 *
 * 权限（V49）：`exception:view` / `assign` / `escalate` / `resolve` / `close` / `reopen`。
 * 注意：新建异常要求 `exception:assign`（后端控制台注解即如此），前端门禁与此对齐。
 */

import { request } from '@/services/request';

/** `TrackingDtos.ExceptionView` 镜像（含 4.23 追加的 6 个处理字段）。 */
export interface ExceptionView {
  id: number;
  exceptionNo: string;
  orderId?: number;
  exceptionType?: string;
  severity?: string;
  status?: string;
  escalatedLevel?: number;
  slaFirstResponseAt?: string;
  firstRespondedAt?: string;
  slaResolveAt?: string;
  resolvedAt?: string;
  closedAt?: string;
  description?: string;
  responsibleParty?: string;
  rootCause?: string;
  solution?: string;
  assignee?: number;
  reopenedAt?: string;
}

/** `TrackingDtos.ExceptionCreateRequest` 镜像。 */
export interface ExceptionCreatePayload {
  orderId?: number;
  trackingEventId?: number;
  exceptionType: string;
  severity: string;
  description?: string;
  occurredAt?: string;
  responsibleParty?: string;
}

export interface ExceptionQuery {
  status?: string;
  severity?: string;
}

function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

export const exceptionService = {
  /** GET /exceptions — 全量列表（后端无分页信封）。 */
  list: (query: ExceptionQuery = {}) =>
    request.get('/exceptions', {
      params: clean({ status: query.status, severity: query.severity }),
    }) as unknown as Promise<ExceptionView[]>,

  /** GET /exceptions/export — 按当前筛选导出 xlsx / pdf（4.34）。 */
  export: (format: 'xlsx' | 'pdf', query: ExceptionQuery = {}) =>
    request.get('/exceptions/export', {
      params: clean({ status: query.status, severity: query.severity, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /exceptions/{id}。 */
  get: (id: number) => request.get(`/exceptions/${id}`) as unknown as Promise<ExceptionView>,

  /** POST /exceptions — 手工登记异常（落 PENDING 并按等级算 SLA）。 */
  create: (payload: ExceptionCreatePayload) =>
    request.post('/exceptions', payload) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/assign — PENDING → PROCESSING，指派处理人。 */
  assign: (id: number, assignee: number) =>
    request.post(`/exceptions/${id}/assign`, { assignee }) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/escalate — PROCESSING/ESCALATED → ESCALATED，升级层级 +1。 */
  escalate: (id: number, reason: string) =>
    request.post(`/exceptions/${id}/escalate`, { reason }) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/ticket — PROCESSING/ESCALATED → TICKETED。 */
  ticket: (id: number, ticketNo: string) =>
    request.post(`/exceptions/${id}/ticket`, { ticketNo }) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/resolve — PROCESSING/ESCALATED → RESOLVED。 */
  resolve: (id: number, solution: string) =>
    request.post(`/exceptions/${id}/resolve`, { solution }) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/close — RESOLVED → CLOSED。 */
  close: (id: number) => request.post(`/exceptions/${id}/close`) as unknown as Promise<ExceptionView>,

  /** POST /exceptions/{id}/reopen — CLOSED → REOPENED。 */
  reopen: (id: number, reason: string) =>
    request.post(`/exceptions/${id}/reopen`, { reason }) as unknown as Promise<ExceptionView>,
};
