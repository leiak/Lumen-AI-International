/**
 * Lumen Admin — 报价 service (Iteration 4.22).
 *
 * 后端：`lumen-quotation` 的 `QuotationController`（`/api/v1/quotations`，8 端点）。
 *
 * 报价是**双轨**：`quotationStatus`（DRAFT→PENDING_APPROVAL→APPROVED→SENT→…）
 * 与 `approvalStatus`（审批轨）各存一份，页面两列都展示，但动作只按 quotationStatus 走。
 *
 * 权限（V46）：只读 `quotation:view`；动作 `quotation:create|submit|approve|reject|send|withdraw`。
 */

import { request } from '@/services/request';

/** `QuotationDtos.ItemView` 镜像。 */
export interface QuotationItemView {
  id?: number;
  feeType?: string;
  feeName?: string;
  feeCategory?: string;
  calcBasis?: string;
  qty?: number;
  unitPrice?: number;
  amount?: number;
  costAmount?: number;
  currencyCode?: string;
  rateSource?: string;
}

/** `QuotationDtos.View` 镜像。 */
export interface QuotationView {
  id: number;
  tenantId?: number;
  quotationNo: string;
  inquiryId?: number;
  customerId?: number;
  quotationStatus: string;
  approvalStatus?: string;
  subtotalAmount?: number;
  discountAmount?: number;
  totalAmount?: number;
  costTotal?: number;
  grossProfit?: number;
  grossMarginPct?: number;
  currencyCode?: string;
  validUntil?: string;
  lockedFxRate?: number;
  lockRateDate?: string;
  priceLockedAt?: string;
  convertedOrderId?: number;
  items?: QuotationItemView[];
}

/** `QuotationDtos.FeeRuleRequest` 镜像（可选：不传则由后端按价目库装载）。 */
export interface QuotationFeeRulePayload {
  feeType?: string;
  feeName?: string;
  feeCategory?: string;
  calcBasis?: string;
  unitPrice?: number;
  costUnitPrice?: number;
  currencyCode?: string;
  rateSource?: string;
  validFrom?: string;
  supplierId?: number;
}

/** `QuotationDtos.ComputeRequest` 镜像（4.62 试算；币种缺省 CNY、折扣缺省 0）. */
export interface QuotationComputePayload {
  inquiryId: number;
  currencyCode?: string;
  discountAmount?: number;
  feeRules?: QuotationFeeRulePayload[];
}

/** `QuotationDtos.ComputeLineView` 镜像（4.62 试算行，不落库）. */
export interface QuotationComputeLine {
  feeType?: string;
  feeName?: string;
  feeCategory?: string;
  calcBasis?: string;
  qty?: number;
  unitPrice?: number;
  amount?: number;
  costAmount?: number;
  currencyCode?: string;
  rateSource?: string;
  supplierId?: number;
}

/** `QuotationDtos.ComputeView` 镜像（4.62 试算结果）. */
export interface QuotationComputeResult {
  lines: QuotationComputeLine[];
  subtotalAmount?: number;
  discountAmount?: number;
  totalAmount?: number;
  costTotal?: number;
  grossProfit?: number;
  grossMarginPct?: number;
  rateSource?: string;
  needsApproval?: boolean;
}

/** `QuotationDtos.ItemRequest` 镜像（4.62 费用行手工编辑；amount 由后端重算）. */
export interface QuotationItemPayload {
  feeType: string;
  feeName: string;
  feeCategory?: string;
  calcBasis: string;
  qty: number;
  unitPrice: number;
  costAmount?: number;
  currencyCode?: string;
}

/** `QuotationDtos.UpdateItemsRequest` 镜像（4.62 整表替换 + 折扣）. */
export interface UpdateQuotationItemsPayload {
  discountAmount?: number;
  items: QuotationItemPayload[];
}

/** `QuotationDtos.CreateDraftRequest` 镜像。 */
export interface CreateQuotationDraftPayload {
  inquiryId: number;
  title?: string;
  currencyCode?: string;
  validDays?: number;
  discountAmount?: number;
  feeRules?: QuotationFeeRulePayload[];
}

export const quotationService = {
  /** GET /quotations — 全量列表（后端无分页信封）。 */
  list: (status?: string, customerId?: number) =>
    request.get('/quotations', {
      params: {
        ...(status ? { status } : {}),
        ...(customerId !== undefined ? { customerId } : {}),
      },
    }) as unknown as Promise<QuotationView[]>,

  /** GET /quotations/export — 按当前筛选导出 xlsx / pdf（4.30）。 */
  export: (format: 'xlsx' | 'pdf', query: { status?: string; customerId?: number } = {}) =>
    request.get('/quotations/export', {
      params: {
        ...(query.status && query.status.trim() ? { status: query.status } : {}),
        ...(query.customerId !== undefined ? { customerId: query.customerId } : {}),
        format,
      },
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /quotations/{id}。 */
  get: (id: number) => request.get(`/quotations/${id}`) as unknown as Promise<QuotationView>,

  /** POST /quotations — 建草稿；费用行由后端按价目库装载（feeRules 可选覆盖）。 */
  createDraft: (payload: CreateQuotationDraftPayload) =>
    request.post('/quotations', payload) as unknown as Promise<QuotationView>,

  /** POST /quotations/{id}/submit — DRAFT → PENDING_APPROVAL。 */
  submit: (id: number) =>
    request.post(`/quotations/${id}/submit`) as unknown as Promise<QuotationView>,

  /** POST /quotations/{id}/approve — 主管通过。 */
  approve: (id: number) =>
    request.post(`/quotations/${id}/approve`) as unknown as Promise<QuotationView>,

  /** POST /quotations/{id}/reject — 主管驳回，原因必填。 */
  reject: (id: number, reason: string) =>
    request.post(`/quotations/${id}/reject`, { reason }) as unknown as Promise<QuotationView>,

  /** POST /quotations/{id}/send — 锁价锁汇率并发送客户。 */
  send: (id: number) => request.post(`/quotations/${id}/send`) as unknown as Promise<QuotationView>,

  /** POST /quotations/{id}/withdraw — 发送后撤回。 */
  withdraw: (id: number) =>
    request.post(`/quotations/${id}/withdraw`) as unknown as Promise<QuotationView>,

  /** POST /quotations/compute — 试算（不落库，币种/折扣/覆盖价目行；4.62）。 */
  compute: (payload: QuotationComputePayload) =>
    request.post('/quotations/compute', payload) as unknown as Promise<QuotationComputeResult>,

  /** PUT /quotations/{id}/items — 草稿/已驳回报价费用行手工编辑（4.62）。 */
  updateItems: (id: number, payload: UpdateQuotationItemsPayload) =>
    request.put(`/quotations/${id}/items`, payload) as unknown as Promise<QuotationView>,
};

export default quotationService;
