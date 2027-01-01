/**
 * 4.60 — 客户门户询价/报价 service.
 *
 * 后端 `CustomerQuotationController`（`/api/customer`）：
 *   GET  /inquiries?status=          — 我的询价列表（JWT 客户过滤）
 *   GET  /inquiries/{id}             — 询价详情（归属校验）
 *   GET  /quotations?status=         — 我的报价列表（仅已发出可见态）
 *   GET  /quotations/{id}            — 报价详情（归属校验）
 *   POST /quotations/{id}/view       — 标记已读（SENT → VIEWED）
 *   POST /quotations/{id}/accept     — 接受报价
 *   POST /quotations/{id}/reject     — 拒绝报价（reason）
 * customerId 由后端从门户 JWT 取，前端不传。
 */

import { http } from './http';
import type { ApiResponse } from '../types/portal';

export interface PortalInquiryCargoView {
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

export interface PortalInquiryView {
  id: number;
  tenantId?: number;
  inquiryNo?: string;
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
  cargo?: PortalInquiryCargoView[];
}

export interface PortalQuotationItemView {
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

export interface PortalQuotationView {
  id: number;
  tenantId?: number;
  quotationNo?: string;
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
  items?: PortalQuotationItemView[];
}

export const INQUIRY_STATUS_LABEL: Record<string, string> = {
  PENDING_ASSIGN: '待分配',
  ASSIGNED: '已分配',
  QUOTING: '报价中',
  QUOTED: '已报价',
  ACCEPTED: '已采纳',
  REJECTED: '已拒绝',
  EXPIRED: '已过期',
  WITHDRAWN: '已撤回',
};

export const QUOTATION_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_APPROVAL: '待审批',
  APPROVAL_REJECTED: '审批驳回',
  APPROVED: '已批准',
  SENT: '已发送',
  VIEWED: '已查看',
  ACCEPTED: '已接受',
  REJECTED: '已拒绝',
  EXPIRED: '已过期',
  WITHDRAWN: '已撤回',
};

export const portalQuotationService = {
  /** GET /customer/inquiries?status= */
  async listInquiries(status?: string): Promise<PortalInquiryView[]> {
    const r = await http.get<ApiResponse<PortalInquiryView[]>>('/customer/inquiries', {
      params: status ? { status } : {},
    });
    return r.data.data;
  },

  /** GET /customer/inquiries/{id} */
  async getInquiry(id: number): Promise<PortalInquiryView> {
    const r = await http.get<ApiResponse<PortalInquiryView>>(`/customer/inquiries/${id}`);
    return r.data.data;
  },

  /** GET /customer/quotations?status= */
  async listQuotations(status?: string): Promise<PortalQuotationView[]> {
    const r = await http.get<ApiResponse<PortalQuotationView[]>>('/customer/quotations', {
      params: status ? { status } : {},
    });
    return r.data.data;
  },

  /** GET /customer/quotations/{id} */
  async getQuotation(id: number): Promise<PortalQuotationView> {
    const r = await http.get<ApiResponse<PortalQuotationView>>(`/customer/quotations/${id}`);
    return r.data.data;
  },

  /** POST /customer/quotations/{id}/view — SENT → VIEWED */
  async markViewed(id: number): Promise<PortalQuotationView> {
    const r = await http.post<ApiResponse<PortalQuotationView>>(`/customer/quotations/${id}/view`);
    return r.data.data;
  },

  /** POST /customer/quotations/{id}/accept */
  async accept(id: number): Promise<PortalQuotationView> {
    const r = await http.post<ApiResponse<PortalQuotationView>>(`/customer/quotations/${id}/accept`);
    return r.data.data;
  },

  /** POST /customer/quotations/{id}/reject */
  async reject(id: number, reason: string): Promise<PortalQuotationView> {
    const r = await http.post<ApiResponse<PortalQuotationView>>(`/customer/quotations/${id}/reject`, {
      reason,
    });
    return r.data.data;
  },
};
