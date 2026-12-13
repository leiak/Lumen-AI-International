/**
 * Lumen Admin — 采购合同 service (Iteration 4.21, 对应 4.20 后端).
 *
 * 后端：`/api/v1/procurement/contracts`。状态机 `PURCHASE_CONTRACT`：
 * DRAFT → ACTIVE → EXPIRED，DRAFT/ACTIVE 可 VOID。
 * 权限：列表 `purchase:view`；其余 `purchase:contract`。
 *
 * 注意：`void` 是 JS 保留字，方法名取 `voidContract`，路径仍是 `/void`。
 */

import { request } from '@/services/request';

/** `ContractView` 镜像。 */
export interface PurchaseContractView {
  id: number;
  contractNo: string;
  supplierId: number;
  contractAmount?: number | string;
  currencyCode?: string;
  validFrom?: string;
  validTo?: string;
  terms?: string;
  status: string;
}

/** `CreateContractRequest` 镜像。 */
export interface CreateContractPayload {
  supplierId: number;
  contractAmount: number;
  currencyCode: string;
  validFrom: string;
  validTo: string;
  terms?: string;
}

export const purchaseContractService = {
  /** GET /procurement/contracts — 可按供应商过滤。 */
  list: (supplierId?: number) =>
    request.get('/procurement/contracts', {
      params: supplierId ? { supplierId } : {},
    }) as unknown as Promise<PurchaseContractView[]>,

  /** GET /procurement/contracts/{id}。 */
  get: (id: number) =>
    request.get(`/procurement/contracts/${id}`) as unknown as Promise<PurchaseContractView>,

  /** POST /procurement/contracts — 新建（初始 DRAFT）。 */
  create: (payload: CreateContractPayload) =>
    request.post('/procurement/contracts', payload) as unknown as Promise<PurchaseContractView>,

  /** POST /procurement/contracts/{id}/activate — DRAFT → ACTIVE。 */
  activate: (id: number) =>
    request.post(`/procurement/contracts/${id}/activate`) as unknown as Promise<PurchaseContractView>,

  /** POST /procurement/contracts/{id}/expire — ACTIVE → EXPIRED。 */
  expire: (id: number) =>
    request.post(`/procurement/contracts/${id}/expire`) as unknown as Promise<PurchaseContractView>,

  /** POST /procurement/contracts/{id}/void — → VOID。 */
  voidContract: (id: number) =>
    request.post(`/procurement/contracts/${id}/void`) as unknown as Promise<PurchaseContractView>,
};

export default purchaseContractService;
