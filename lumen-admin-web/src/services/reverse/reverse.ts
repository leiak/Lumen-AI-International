/**
 * Lumen Admin — 逆向物流 service (Iteration 4.24).
 *
 * 后端：`lumen-reverse` 的 `ReverseController`（`/api/v1/reverse`）。
 * T1 把 `GET /requests` 与 `GET /orders` 的强制业务键改成可选并加了 status，
 * 本客户端支持全量列表与按状态/业务键过滤两种用法。
 *
 * DecisionRequest = {approverId, reason}；RefundRequest = {amount}；
 * ReceiveRequest = {items:[{sku,qty,batchNo}]}；DisposeRequest = {inspectedBy,result,disposition,remark,items}。
 * 权限（V53）：`reverse:view|request|approve|receive|dispose`。
 */

import { request } from '@/services/request';

/** `ReverseDtos.RequestView` 镜像。 */
export interface ReturnRequestView {
  id: number;
  returnNo?: string;
  requestId?: string;
  customerId?: number;
  orderId?: number;
  returnType?: string;
  reason?: string;
  returnQty?: number;
  requestStatus: string;
  approverId?: number;
  returnOrderId?: number;
  decisionAt?: string;
}

/** `ReverseDtos.OrderView` 镜像。 */
export interface ReturnOrderView {
  id: number;
  returnOrderNo?: string;
  requestRef?: number;
  originType?: string;
  returnOrderStatus: string;
  returnFreight?: number;
  refundAmount?: number;
  items?: ReturnItemView[];
}

/** `ReverseDtos.ItemView` 镜像。 */
export interface ReturnItemView {
  id?: number;
  returnOrderId?: number;
  sku?: string;
  qty?: number;
  batchNo?: string;
  disposition?: string;
  processedQty?: number;
}

/** `ReverseDtos.InspectionView` 镜像。 */
export interface InspectionView {
  id?: number;
  returnOrderId?: number;
  inspectedBy?: number;
  result?: string;
  disposition?: string;
  remark?: string;
}

export interface CreateRequestPayload {
  customerId?: number;
  orderId?: number;
  returnType?: string;
  reason?: string;
  reasonCode?: string;
  returnQty?: number;
  requestId?: string;
}

export interface DecisionPayload {
  approverId?: number;
  reason?: string;
}

export interface ReceiveItemPayload {
  sku?: string;
  qty?: number;
  batchNo?: string;
}

export interface DisposePayload {
  inspectedBy?: number;
  result?: string;
  disposition?: string;
  remark?: string;
  items?: Array<{ sku?: string; processedQty?: number; disposition?: string }>;
}

export interface ReverseQuery {
  status?: string;
  customerId?: number;
  requestId?: number;
}

function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

export const reverseService = {
  /** GET /reverse/requests — 退货申请列表（本迭代 T1 支持 status 与可选 customerId）。 */
  listRequests: (query: ReverseQuery = {}) =>
    request.get('/reverse/requests', {
      params: clean({ status: query.status, customerId: query.customerId }),
    }) as unknown as Promise<ReturnRequestView[]>,

  /** GET /reverse/requests/{id}。 */
  getRequest: (id: number) =>
    request.get(`/reverse/requests/${id}`) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests — 建申请（落 DRAFT）。 */
  createRequest: (payload: CreateRequestPayload) =>
    request.post('/reverse/requests', payload) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/submit。 */
  submit: (id: number) =>
    request.post(`/reverse/requests/${id}/submit`) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/approve。 */
  approve: (id: number, payload: DecisionPayload) =>
    request.post(`/reverse/requests/${id}/approve`, payload) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/reject。 */
  reject: (id: number, payload: DecisionPayload) =>
    request.post(`/reverse/requests/${id}/reject`, payload) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/dispatch — 下发并返回指令。 */
  dispatch: (id: number) =>
    request.post(`/reverse/requests/${id}/dispatch`) as unknown as Promise<ReturnOrderView>,

  /** POST /reverse/orders/{id}/receive。 */
  receive: (id: number, items: ReceiveItemPayload[]) =>
    request.post(`/reverse/orders/${id}/receive`, { items }) as unknown as Promise<ReturnOrderView>,

  /** POST /reverse/orders/{id}/inspect — 后端 Map 取 inspectedBy（可选）。 */
  inspect: (id: number, inspectedBy?: number) =>
    request.post(`/reverse/orders/${id}/inspect`, { inspectedBy }) as unknown as Promise<ReturnOrderView>,

  /** POST /reverse/orders/{id}/dispose。 */
  dispose: (id: number, payload: DisposePayload) =>
    request.post(`/reverse/orders/${id}/dispose`, payload) as unknown as Promise<ReturnOrderView>,

  /** POST /reverse/requests/{id}/refund。 */
  refund: (id: number, amount: number) =>
    request.post(`/reverse/requests/${id}/refund`, { amount }) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/close。 */
  close: (id: number) =>
    request.post(`/reverse/requests/${id}/close`) as unknown as Promise<ReturnRequestView>,

  /** POST /reverse/requests/{id}/reject-shipment — 后端 Map 取 reason。 */
  rejectShipment: (id: number, reason: string) =>
    request.post(`/reverse/requests/${id}/reject-shipment`, { reason }) as unknown as Promise<void>,

  /** GET /reverse/requests/export — 按当前筛选导出 xlsx / pdf（4.33）。 */
  exportRequests: (format: 'xlsx' | 'pdf', query: ReverseQuery = {}) =>
    request.get('/reverse/requests/export', {
      params: clean({ status: query.status, customerId: query.customerId, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /reverse/orders/{id}。 */
  getOrder: (id: number) =>
    request.get(`/reverse/orders/${id}`) as unknown as Promise<ReturnOrderView>,

  /** GET /reverse/orders — 逆向单列表（本迭代 T1 支持 status 与可选 requestId）。 */
  listOrders: (query: ReverseQuery = {}) =>
    request.get('/reverse/orders', {
      params: clean({ status: query.status, requestId: query.requestId }),
    }) as unknown as Promise<ReturnOrderView[]>,

  /** GET /reverse/orders/export — 按当前筛选导出 xlsx / pdf（4.33）。 */
  exportOrders: (format: 'xlsx' | 'pdf', query: ReverseQuery = {}) =>
    request.get('/reverse/orders/export', {
      params: clean({ status: query.status, requestId: query.requestId, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /reverse/orders/{id}/items。 */
  items: (id: number) =>
    request.get(`/reverse/orders/${id}/items`) as unknown as Promise<ReturnItemView[]>,

  /** GET /reverse/orders/{id}/inspections。 */
  inspections: (id: number) =>
    request.get(`/reverse/orders/${id}/inspections`) as unknown as Promise<InspectionView[]>,

  /** POST /reverse/orders/{id}/close — 关逆向单。 */
  closeOrder: (id: number) =>
    request.post(`/reverse/orders/${id}/close`) as unknown as Promise<ReturnOrderView>,
};
