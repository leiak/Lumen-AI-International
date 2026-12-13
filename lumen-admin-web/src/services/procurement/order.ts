/**
 * Lumen Admin — 采购订单 service (Iteration 4.21, 对应 4.20 后端).
 *
 * 后端：`/api/v1/procurement/orders`。状态机 `PURCHASE_ORDER`（9 态）：
 * DRAFT → SUBMITTED → CONFIRMED → PARTIAL_RECEIVED → RECEIVED → CLOSED，
 * 另有 CANCELLED。收货按 SKU 累积 `receivedQty`，质量状态四态。
 * 权限：list/get `purchase:view`；submit/confirm/cancel/close `purchase:order`；
 *       receive `purchase:receive`。
 */

import { request } from '@/services/request';

/** `OrderItemView` 镜像 —— `receivedQty` 是分批收货的累积值。 */
export interface PurchaseOrderItemView {
  id?: number;
  sku: string;
  itemName?: string;
  qty: number | string;
  unitPrice?: number | string;
  amount?: number | string;
  receivedQty?: number | string;
  qualityStatus?: string;
  uom?: string;
  remark?: string;
}

/** `OrderView` 镜像。 */
export interface PurchaseOrderView {
  id: number;
  poNo: string;
  prId?: number;
  supplierId?: number;
  contractId?: number;
  poStatus: string;
  orderAmount?: number | string;
  currencyCode?: string;
  eta?: string;
  receivedAt?: string;
  cancelReason?: string;
  remark?: string;
  items?: PurchaseOrderItemView[];
}

/** 列表查询参数 —— 逐字对应控制器声明的 `@RequestParam`。 */
export interface ListPurchaseOrdersParams {
  supplierId?: number;
  status?: string;
}

/** `ReceiveLine` 镜像。 */
export interface ReceiveLinePayload {
  sku: string;
  qty: number;
  qualityStatus: string;
  remark?: string;
}

/** `ReceiveRequest` 镜像。 */
export interface ReceivePayload {
  receivedBy?: number;
  remark?: string;
  lines: ReceiveLinePayload[];
}

export const purchaseOrderService = {
  /** GET /procurement/orders — 可按供应商 + 状态过滤。 */
  list: (params: ListPurchaseOrdersParams = {}) => {
    const query: Record<string, unknown> = {};
    if (params.supplierId !== undefined && params.supplierId !== null) query.supplierId = params.supplierId;
    if (params.status) query.status = params.status;
    return request.get('/procurement/orders', {
      params: query,
    }) as unknown as Promise<PurchaseOrderView[]>;
  },

  /** GET /procurement/orders/{id} — 详情含明细。 */
  get: (id: number) =>
    request.get(`/procurement/orders/${id}`) as unknown as Promise<PurchaseOrderView>,

  /** POST /procurement/orders/{id}/submit — DRAFT → SUBMITTED。 */
  submit: (id: number) =>
    request.post(`/procurement/orders/${id}/submit`) as unknown as Promise<PurchaseOrderView>,

  /** POST /procurement/orders/{id}/confirm — SUBMITTED → CONFIRMED。 */
  confirm: (id: number) =>
    request.post(`/procurement/orders/${id}/confirm`) as unknown as Promise<PurchaseOrderView>,

  /** POST /procurement/orders/{id}/cancel — → CANCELLED（reason 必填）。 */
  cancel: (id: number, reason: string) =>
    request.post(`/procurement/orders/${id}/cancel`, { reason }) as unknown as Promise<PurchaseOrderView>,

  /** POST /procurement/orders/{id}/receive — 分批收货，全收满转 RECEIVED。 */
  receive: (id: number, payload: ReceivePayload) =>
    request.post(`/procurement/orders/${id}/receive`, payload) as unknown as Promise<PurchaseOrderView>,

  /** POST /procurement/orders/{id}/close — RECEIVED → CLOSED。 */
  close: (id: number) =>
    request.post(`/procurement/orders/${id}/close`) as unknown as Promise<PurchaseOrderView>,
};

export default purchaseOrderService;
