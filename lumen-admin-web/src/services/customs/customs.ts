/**
 * Lumen Admin — 报关 service (Iteration 4.23).
 *
 * 后端：`lumen-customs` 的 `CustomsController`（`/api/v1/customs/declarations`）。
 * 本迭代给后端补了 `GET /customs/declarations?status=&orderId=`（T1）：
 * 此前只有按委托单查（`GET /orders/{orderId}`），管理端列表页没有数据源。
 *
 * 后端动作接参口径（`Map<String,Object>`）：`inspect` 取 `result`；
 * `reject`/`cancel`/`void`/`return`/`inspect-exception` 取 `reason`（4.41）、`redraft` 可选；
 * `pre-submit`/`submit`/`release`/`close` 无请求体。
 * `void` 是 JS 保留字 → 方法名 `voided`，路径仍是 `/{id}/void`。
 *
 * 权限（V50）：`customs:create|view|submit|inspect|release|reject|close|cancel|void`。
 * 注意 `POST /{id}/return` 后端注解是 `customs:create`（复用建单权限）。
 */

import { request } from '@/services/request';

/** `CustomsDtos.ItemView` 镜像。 */
export interface CustomsItemView {
  itemNo?: number;
  hsCode?: string;
  cargoNameCn?: string;
  qty?: number;
  unit?: string;
  totalValue?: number;
  regulationDoc?: string;
  docNo?: string;
  taxAmount?: number;
}

/** `CustomsDtos.View` 镜像。 */
export interface CustomsDeclarationView {
  id: number;
  declarationNo: string;
  customsNo?: string;
  orderId?: number;
  declarationType?: string;
  declarationStatus: string;
  totalDeclValue?: number;
  totalTax?: number;
  docStatus?: string;
  requestId?: string;
  declareAt?: string;
  releaseAt?: string;
  remark?: string;
  items?: CustomsItemView[];
}

/** `CustomsDtos.ItemRequest` 镜像。 */
export interface CustomsItemPayload {
  itemNo?: number;
  hsCode?: string;
  cargoNameCn?: string;
  cargoNameEn?: string;
  brand?: string;
  model?: string;
  specs?: string;
  qty?: number;
  unit?: string;
  unitPrice?: number;
  totalValue?: number;
  currencyCode?: string;
  originCountry?: string;
  docNo?: string;
}

/** `CustomsDtos.DocumentRequest` 镜像。 */
export interface CustomsDocumentPayload {
  docType?: string;
  docNo?: string;
  issueDate?: string;
  fileId?: number;
}

/** `CustomsDtos.CreateRequest` 镜像（`items` 后端强制非空）。 */
export interface CustomsCreatePayload {
  orderId?: number;
  bookingId?: number;
  blNo?: string;
  declarationType?: string;
  tradeMode?: string;
  transportMode?: string;
  originCountry?: string;
  destCountry?: string;
  declCompanyId?: number;
  consignorId?: number;
  consigneeId?: number;
  totalDeclValue?: number;
  currencyCode?: string;
  exchangeRate?: number;
  requestId?: string;
  remark?: string;
  items: CustomsItemPayload[];
  documents?: CustomsDocumentPayload[];
}

export interface CustomsQuery {
  status?: string;
  orderId?: number;
}

function clean(params: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(
    Object.entries(params).filter(
      ([, v]) => v !== undefined && v !== null && String(v).trim() !== '',
    ),
  );
}

/** 导出格式（4.28）。 */
export type CustomsExportFormat = 'xlsx' | 'pdf';

export const customsService = {
  /** GET /customs/declarations — 全量列表（后端无分页信封）。 */
  list: (query: CustomsQuery = {}) =>
    request.get('/customs/declarations', {
      params: clean({ status: query.status, orderId: query.orderId }),
    }) as unknown as Promise<CustomsDeclarationView[]>,

  /**
   * GET /customs/declarations/export — 按当前筛选导出 xlsx/pdf（4.28）。
   * 后端返回二进制（非 R<T> 信封），走 responseType: 'blob'，由页面触发下载。
   */
  export: (format: CustomsExportFormat, query: CustomsQuery = {}) =>
    request.get('/customs/declarations/export', {
      params: clean({ status: query.status, orderId: query.orderId, format }),
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /customs/declarations/{id}。 */
  get: (id: number) =>
    request.get(`/customs/declarations/${id}`) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations — 建单（落 DRAFT，明细必须至少一行）。 */
  create: (payload: CustomsCreatePayload) =>
    request.post('/customs/declarations', payload) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/pre-submit — DRAFT → PENDING_DECLARE（资料齐备校验）。 */
  preSubmit: (id: number) =>
    request.post(`/customs/declarations/${id}/pre-submit`) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/submit — PENDING_DECLARE → DECLARED（单一窗口外发）。 */
  submit: (id: number) =>
    request.post(`/customs/declarations/${id}/submit`) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/inspect — DECLARED → INSPECTING（登记查验结果）。 */
  inspect: (id: number, result: string) =>
    request.post(`/customs/declarations/${id}/inspect`, { result }) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/release — DECLARED/INSPECTING → RELEASED。 */
  release: (id: number) =>
    request.post(`/customs/declarations/${id}/release`) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/reject — DECLARED → REJECTED（海关退单）。 */
  reject: (id: number, reason: string) =>
    request.post(`/customs/declarations/${id}/reject`, { reason }) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/close — RELEASED → CLOSED（结关归档）。 */
  close: (id: number) =>
    request.post(`/customs/declarations/${id}/close`) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/cancel — DECLARED/RELEASED → CANCELLED（退关）。 */
  cancel: (id: number, reason: string) =>
    request.post(`/customs/declarations/${id}/cancel`, { reason }) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/void — DRAFT/PENDING_DECLARE → VOIDED（作废）。 */
  voided: (id: number, reason: string) =>
    request.post(`/customs/declarations/${id}/void`, { reason }) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/return — DRAFT → RETURNED（资料退回，权限复用 customs:create）。 */
  returnToDraft: (id: number, reason: string) =>
    request.post(`/customs/declarations/${id}/return`, { reason }) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/redraft — RETURNED → DRAFT（4.41 重新编辑，可选 reason）。 */
  redraft: (id: number, reason?: string) =>
    (reason
      ? request.post(`/customs/declarations/${id}/redraft`, { reason })
      : request.post(`/customs/declarations/${id}/redraft`)) as unknown as Promise<CustomsDeclarationView>,

  /** POST /customs/declarations/{id}/inspect-exception — INSPECTING → INSPECTION_EXCEPTION（4.41）。 */
  inspectException: (id: number, reason: string) =>
    request.post(`/customs/declarations/${id}/inspect-exception`, { reason }) as unknown as Promise<CustomsDeclarationView>,
};
