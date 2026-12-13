/**
 * Lumen Admin — 采购供应商 service (Iteration 4.21, 对应 4.20 后端).
 *
 * 后端：`lumen-procurement` 的 `ProcurementController`（`/api/v1/procurement/suppliers`）。
 * 权限：列表 `purchase:view`；新建与启停用 `purchase:supplier`。
 *
 * 所有方法经共享 `request` 实例转发 —— 401 刷新重试与 `R<T>` 信封拆包由拦截器统一处理，
 * 页面只见 `data`。类型逐字镜像后端 `ProcurementDtos.SupplierView`。
 */

import { request } from '@/services/request';

/** `SupplierView` 镜像。 */
export interface PurchaseSupplierView {
  id: number;
  supplierNo: string;
  name: string;
  contactName?: string;
  contactPhone?: string;
  email?: string;
  category?: string;
  status: string;
  paymentTerms?: string;
  remark?: string;
}

/** `CreateSupplierRequest` 镜像。`code` 留空则由 `SUP` 规则自动编号。 */
export interface CreateSupplierPayload {
  code?: string;
  name: string;
  contactName?: string;
  contactPhone?: string;
  email?: string;
  category?: string;
  paymentTerms?: string;
  remark?: string;
}

export const purchaseSupplierService = {
  /** GET /procurement/suppliers — 全量列表（可按状态过滤，后端无分页信封）。 */
  list: (status?: string) =>
    request.get('/procurement/suppliers', {
      params: status ? { status } : {},
    }) as unknown as Promise<PurchaseSupplierView[]>,

  /** GET /procurement/suppliers/{id}。 */
  get: (id: number) =>
    request.get(`/procurement/suppliers/${id}`) as unknown as Promise<PurchaseSupplierView>,

  /** POST /procurement/suppliers — 新建。 */
  create: (payload: CreateSupplierPayload) =>
    request.post('/procurement/suppliers', payload) as unknown as Promise<PurchaseSupplierView>,

  /** POST /procurement/suppliers/{id}/status — 启用 / 停用。 */
  changeStatus: (id: number, status: string) =>
    request.post(`/procurement/suppliers/${id}/status`, { status }) as unknown as Promise<PurchaseSupplierView>,
};

export default purchaseSupplierService;
