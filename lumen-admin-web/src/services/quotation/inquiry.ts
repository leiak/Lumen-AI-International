/**
 * Lumen Admin — 询价 service (Iteration 4.22).
 *
 * 后端：`lumen-quotation` 的 `InquiryController`（`/api/v1/inquiries`，8 端点）。
 * `request` 的 baseURL 已含 `/api/v1`，故这里路径从 `/inquiries` 起。
 *
 * 权限（V46）：只读 `inquiry:view`；动作 `inquiry:create|assign|accept|forward|withdraw`。
 * 类型逐字镜像后端 `InquiryDtos.View` / `CargoView`。
 */

import { request } from '@/services/request';

/** `InquiryDtos.CargoView` 镜像。 */
export interface InquiryCargoView {
  id?: number;
  cargoNameCn?: string;
  cargoNameEn?: string;
  hsCode?: string;
  pkgType?: string;
  qty?: number;
  unit?: string;
  weightKg?: number;
  volumeCbm?: number;
  cargoValue?: number;
  currencyCode?: string;
  remark?: string;
}

/** `InquiryDtos.View` 镜像。 */
export interface InquiryView {
  id: number;
  tenantId?: number;
  inquiryNo: string;
  inquiryStatus: string;
  customerId?: number;
  contactName?: string;
  contactPhone?: string;
  originPort?: string;
  destPort?: string;
  etd?: string;
  cargoReadyDate?: string;
  urgentFlag?: boolean;
  slaDueAt?: string;
  respondedAt?: string;
  assignedSalesId?: number;
  acceptedQuotationId?: number;
  convertedOrderId?: number;
  remark?: string;
  cargo?: InquiryCargoView[];
}

/** `InquiryDtos.CargoRequest` 镜像（新建询价时上送的货物行）。 */
export interface CreateInquiryCargoPayload {
  cargoNameCn?: string;
  cargoNameEn?: string;
  hsCode?: string;
  pkgType?: string;
  qty?: number;
  unit?: string;
  weightKg?: number;
  volumeCbm?: number;
  lengthCm?: number;
  widthCm?: number;
  heightCm?: number;
  stackable?: boolean;
  cargoValue?: number;
  currencyCode?: string;
  remark?: string;
}

/** `InquiryDtos.CreateRequest` 镜像。字段多，页面只填其中一部分，其余保持可选。 */
export interface CreateInquiryPayload {
  type?: string;
  customerId?: number;
  contactName?: string;
  contactPhone?: string;
  source?: string;
  originPort?: string;
  destPort?: string;
  tradeDirection?: string;
  incoterms?: string;
  serviceType?: string;
  etd?: string;
  eta?: string;
  cargoReadyDate?: string;
  transitDays?: number;
  totalQty?: number;
  totalWeightKg?: number;
  totalVolumeCbm?: number;
  containerQty?: number;
  containerType?: string;
  insuranceFlag?: boolean;
  customsFlag?: boolean;
  truckingFlag?: boolean;
  deliveryFlag?: boolean;
  warehouseFlag?: boolean;
  packingFlag?: boolean;
  specialRequirement?: string;
  urgentFlag?: boolean;
  remark?: string;
  cargo?: CreateInquiryCargoPayload[];
}

export const inquiryService = {
  /** GET /inquiries — 全量列表（后端无分页信封）。 */
  list: (status?: string, customerId?: number) =>
    request.get('/inquiries', {
      params: {
        ...(status ? { status } : {}),
        ...(customerId !== undefined ? { customerId } : {}),
      },
    }) as unknown as Promise<InquiryView[]>,

  /** GET /inquiries/export — 按当前筛选导出 xlsx / pdf（4.30）。 */
  export: (format: 'xlsx' | 'pdf', query: { status?: string; customerId?: number } = {}) =>
    request.get('/inquiries/export', {
      params: {
        ...(query.status && query.status.trim() ? { status: query.status } : {}),
        ...(query.customerId !== undefined ? { customerId: query.customerId } : {}),
        format,
      },
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /inquiries/{id}。 */
  get: (id: number) => request.get(`/inquiries/${id}`) as unknown as Promise<InquiryView>,

  /** POST /inquiries — 新建询价（落 PENDING_ASSIGN 并起 SLA）。 */
  create: (payload: CreateInquiryPayload) =>
    request.post('/inquiries', payload) as unknown as Promise<InquiryView>,

  /** POST /inquiries/{id}/assign — 分配销售（主管）。 */
  assign: (id: number, salesId?: number) =>
    request.post(`/inquiries/${id}/assign`, { salesId }) as unknown as Promise<void>,

  /** POST /inquiries/{id}/accept — 销售接单，PENDING→ASSIGNED 之后进入 QUOTING。 */
  accept: (id: number) => request.post(`/inquiries/${id}/accept`) as unknown as Promise<void>,

  /** POST /inquiries/{id}/forward — 主管转派回待分配。 */
  forward: (id: number) => request.post(`/inquiries/${id}/forward`) as unknown as Promise<void>,

  /** POST /inquiries/{id}/withdraw — 撤回（仅 PENDING_ASSIGN）。 */
  withdraw: (id: number) => request.post(`/inquiries/${id}/withdraw`) as unknown as Promise<void>,
};

export default inquiryService;
