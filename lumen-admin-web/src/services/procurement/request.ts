/**
 * Lumen Admin — 采购申请 service (Iteration 4.21, 对应 4.20 后端).
 *
 * 后端：`/api/v1/procurement/requests`。状态机 `PURCHASE_REQUEST`：
 * DRAFT → PENDING_APPROVAL → APPROVED / REJECTED → CONVERTED。
 * 权限：list/get `purchase:view`；create/submit `purchase:request`；
 *       approve/reject `purchase:approve`；convert `purchase:order`。
 */

import { request } from '@/services/request';

/** `RequestItemView` 镜像。 */
export interface PurchaseRequestItemView {
  id?: number;
  sku: string;
  itemName?: string;
  qty: number | string;
  unitPrice?: number | string;
  amount?: number | string;
  uom?: string;
}

/** `RequestView` 镜像（列表与详情同构，详情带 items）。 */
export interface PurchaseRequestView {
  id: number;
  prNo: string;
  requestId?: string;
  requestedBy?: number;
  reqType?: string;
  budgetAmount?: number | string;
  totalAmount?: number | string;
  currencyCode?: string;
  requestStatus: string;
  approverId?: number;
  decisionAt?: string;
  decisionReason?: string;
  poId?: number;
  remark?: string;
  items?: PurchaseRequestItemView[];
}

/** `RequestItemRequest` 镜像（新建时的明细行）。 */
export interface PurchaseRequestItemPayload {
  sku: string;
  itemName?: string;
  qty: number;
  unitPrice?: number;
  uom?: string;
}

/** `CreateRequestRequest` 镜像。`requestId` 是幂等键。 */
export interface CreatePurchaseRequestPayload {
  requestId: string;
  requestedBy?: number;
  reqType?: string;
  budgetAmount?: number;
  currencyCode?: string;
  remark?: string;
  items: PurchaseRequestItemPayload[];
}

/** `DecisionRequest` 镜像（审批与驳回共用）。 */
export interface PurchaseDecisionPayload {
  approverId?: number;
  approvalLevel?: string;
  reason?: string;
}

/** `ConvertRequest` 镜像（PR → PO）。 */
export interface ConvertToOrderPayload {
  supplierId: number;
  contractId?: number;
  eta?: string;
  remark?: string;
}

export const purchaseRequestService = {
  /** GET /procurement/requests — 全量列表（可按状态过滤）。 */
  list: (status?: string) =>
    request.get('/procurement/requests', {
      params: status ? { status } : {},
    }) as unknown as Promise<PurchaseRequestView[]>,

  /** GET /procurement/requests/{id} — 详情含明细。 */
  get: (id: number) =>
    request.get(`/procurement/requests/${id}`) as unknown as Promise<PurchaseRequestView>,

  /** POST /procurement/requests — 新建（按 requestId 幂等）。 */
  create: (payload: CreatePurchaseRequestPayload) =>
    request.post('/procurement/requests', payload) as unknown as Promise<PurchaseRequestView>,

  /** POST /procurement/requests/{id}/submit — DRAFT → PENDING_APPROVAL。 */
  submit: (id: number) =>
    request.post(`/procurement/requests/${id}/submit`) as unknown as Promise<PurchaseRequestView>,

  /** POST /procurement/requests/{id}/approve — PENDING_APPROVAL → APPROVED。 */
  approve: (id: number, decision: PurchaseDecisionPayload = {}) =>
    request.post(`/procurement/requests/${id}/approve`, decision) as unknown as Promise<PurchaseRequestView>,

  /** POST /procurement/requests/{id}/reject — PENDING_APPROVAL → REJECTED（reason 必填）。 */
  reject: (id: number, decision: PurchaseDecisionPayload) =>
    request.post(`/procurement/requests/${id}/reject`, decision) as unknown as Promise<PurchaseRequestView>,

  /** POST /procurement/requests/{id}/convert — APPROVED → CONVERTED，返回新建的 PO。 */
  convert: (id: number, payload: ConvertToOrderPayload) =>
    request.post(`/procurement/requests/${id}/convert`, payload) as unknown as Promise<{ id: number; poNo: string }>,
};

export default purchaseRequestService;
