/**
 * 4.60 — 客户门户订舱/单证只读 service.
 *
 * 后端 `CustomerBookingController`（`/api/customer/bookings`）：
 *   GET  /                      — 我的订舱列表（status 可选）
 *   GET  /{id}                  — 订舱详情（归属校验）
 *   GET  /{id}/bls              — 提单列表（只读）
 *   GET  /{id}/sis              — 补料列表（只读）
 *   GET  /{id}/containers       — 集装箱列表（只读）
 * 提单确认/驳回走既有 `CustomerBlController`（`/api/customer/bl/{id}/confirm|return`）。
 * 门户端无订舱创建/状态动作、无补料/集装箱写操作。
 */

import { http } from './http';
import type { ApiResponse } from '../types/portal';

export interface PortalBookingCargoView {
  id?: number;
  containerNo?: string;
  containerTypeCode?: string;
  qty?: number;
  weightKg?: number;
  volumeCbm?: number;
  cargoDesc?: string;
  isDangerous?: boolean;
  unNo?: string;
}

export interface PortalBookingView {
  id: number;
  bookingNo?: string;
  orderId?: number;
  carrierId?: number;
  bookingStatus: string;
  bookingChannel?: string;
  bookingConfirmNo?: string;
  requestId?: string;
  etd?: string;
  eta?: string;
  remark?: string;
  vesselName?: string;
  voyageNo?: string;
  originPort?: string;
  destPort?: string;
  cutOffAt?: string;
  contractNo?: string;
  allocatedSpace?: string;
  cargo?: PortalBookingCargoView[];
  vgmCutOffAt?: string;
  siCutOffAt?: string;
  customsCutOffAt?: string;
  dgrCutOffAt?: string;
  gatewayAttempts?: number;
  lastGatewayError?: string;
}

export interface PortalBlCargoView {
  id?: number;
  marks?: string;
  cargoDesc?: string;
  pkgs?: number;
  hsCode?: string;
  pkgType?: string;
  weightKg?: number;
  volumeCbm?: number;
  cargoValue?: number;
  currencyCode?: string;
}

export interface PortalBlView {
  id: number;
  blNo?: string;
  bookingId?: number;
  orderId?: number;
  blStatus: string;
  releaseType?: string;
  issueDate?: string;
  settlementConfirmed?: boolean;
  remark?: string;
  cargo?: PortalBlCargoView[];
  blType?: string;
  freightTerm?: string;
  originalCopies?: number;
  totalPkgs?: number;
  totalWeight?: number;
  totalVolume?: number;
  marksAndNos?: string;
  cargoDesc?: string;
  amendFee?: number;
  releasedTo?: string;
}

export interface PortalSiView {
  id: number;
  siNo?: string;
  bookingId?: number;
  blId?: number | null;
  siStatus: string;
  submitAt?: string;
  confirmAt?: string;
  rejectReason?: string;
  vgmWeightKg?: number;
  vgmMethod?: string;
  vgmCertNo?: string;
  amsNo?: string;
  ensNo?: string;
  afrNo?: string;
  isrNo?: string;
  isDangerous?: boolean;
  siCompletedAt?: string;
}

export interface PortalContainerView {
  id: number;
  containerNo?: string;
  bookingId?: number;
  blId?: number | null;
  sealNo?: string;
  sealStatus?: string;
  currentStatus: string;
  containerTypeCode?: string;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  etd?: string;
  eta?: string;
  gateInAt?: string;
  loadedAt?: string;
  dischargedAt?: string;
}

export const BOOKING_STATUS_LABEL: Record<string, string> = {
  PENDING: '待提交',
  APPLYING: '外发中',
  BOOKED: '已接单',
  CONFIRMED: '已确认',
  ALLOCATED: '已放舱',
  CUTOFF_PASSED: '截关已过',
  LOADED: '已装船',
  RETURNED: '已退舱',
  AMENDED: '已变更',
  CANCELLED: '已取消',
};

export const BOOKING_CHANNEL_LABEL: Record<string, string> = {
  EMAIL: '邮件',
  EDI: 'EDI',
  API: 'API',
  PHONE: '电话',
  WECHAT: '微信',
};

export const BL_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_CONFIRM: '待客户确认',
  CONFIRMED: '已确认',
  AMENDED: '已改单',
  ISSUED: '已签发',
  RELEASED: '已放单',
  TELEX_RELEASE: '已电放',
  VOIDED: '已作废',
};

export const BL_TYPE_LABEL: Record<string, string> = {
  ORIGINAL: '正本提单',
  TELEX: '电放提单',
  SWB: '海运单',
};

export const SI_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  SUBMITTED: '已提交',
  CONFIRMED: '已确认',
  REJECTED: '已驳回',
  COMPLETED: '已归档',
};

export const VGM_METHOD_LABEL: Record<string, string> = {
  WEIGH: '过磅',
  CALCULATE: '计算',
};

export const CONTAINER_STATUS_LABEL: Record<string, string> = {
  PRE_PICKUP: '待提空柜',
  PICKED: '已提空柜',
  STUFFED: '已装箱',
  GATED_IN: '已进港',
  LOADED: '已装船',
  IN_TRANSIT: '在途',
  DISCHARGED: '已卸船',
  DELIVERED_OUT: '已提货出港',
  DISPATCHED: '已派送',
  SIGNED: '已签收',
  EXCEPTION: '异常',
};

export const portalBookingService = {
  /** GET /customer/bookings?status= */
  async list(status?: string): Promise<PortalBookingView[]> {
    const r = await http.get<ApiResponse<PortalBookingView[]>>('/customer/bookings', {
      params: status ? { status } : {},
    });
    return r.data.data;
  },

  /** GET /customer/bookings/{id} */
  async detail(id: number): Promise<PortalBookingView> {
    const r = await http.get<ApiResponse<PortalBookingView>>(`/customer/bookings/${id}`);
    return r.data.data;
  },

  /** GET /customer/bookings/{id}/bls */
  async listBls(bookingId: number): Promise<PortalBlView[]> {
    const r = await http.get<ApiResponse<PortalBlView[]>>(`/customer/bookings/${bookingId}/bls`);
    return r.data.data;
  },

  /** GET /customer/bookings/{id}/sis */
  async listSis(bookingId: number): Promise<PortalSiView[]> {
    const r = await http.get<ApiResponse<PortalSiView[]>>(`/customer/bookings/${bookingId}/sis`);
    return r.data.data;
  },

  /** GET /customer/bookings/{id}/containers */
  async listContainers(bookingId: number): Promise<PortalContainerView[]> {
    const r = await http.get<ApiResponse<PortalContainerView[]>>(
      `/customer/bookings/${bookingId}/containers`,
    );
    return r.data.data;
  },

  /** GET /customer/bl/{id} */
  async getBl(id: number): Promise<PortalBlView> {
    const r = await http.get<ApiResponse<PortalBlView>>(`/customer/bl/${id}`);
    return r.data.data;
  },

  /** POST /customer/bl/{id}/confirm — 客户确认提单 */
  async confirmBl(id: number): Promise<PortalBlView> {
    const r = await http.post<ApiResponse<PortalBlView>>(`/customer/bl/${id}/confirm`);
    return r.data.data;
  },

  /** POST /customer/bl/{id}/return — 客户驳回提单（reason） */
  async returnBl(id: number, reason: string): Promise<PortalBlView> {
    const r = await http.post<ApiResponse<PortalBlView>>(`/customer/bl/${id}/return`, { reason });
    return r.data.data;
  },
};
