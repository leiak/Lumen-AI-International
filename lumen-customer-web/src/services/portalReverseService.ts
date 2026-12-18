import { http } from './http';
import type { ApiResponse } from '../types/portal';

/**
 * 4.25-T1 — 客户侧退货单只读 service.
 *
 * 后端 `CustomerReverseController`：myRequests / myRequest / myOrder / myOrderInspections 四个 GET，
 * customerId 只从 JWT 取；myOrder 与质检记录都先按 requestRef 校验申请归属再返回。
 * 客户侧无提交/审批/收货/退费端点，页面只读。
 */

export interface PortalReturnRequest {
  id: number;
  returnNo?: string;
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

export interface PortalReturnItem {
  id?: number;
  returnOrderId?: number;
  sku?: string;
  qty?: number;
  batchNo?: string;
  disposition?: string;
  processedQty?: number;
}

export interface PortalReturnOrder {
  id: number;
  returnOrderNo?: string;
  requestRef?: number;
  originType?: string;
  returnOrderStatus: string;
  returnFreight?: number;
  refundAmount?: number;
  items?: PortalReturnItem[];
}

/** 4.40 — 质检处置记录（GET /customer/reverse/orders/{id}/inspections）. */
export interface PortalInspection {
  id: number;
  returnOrderId?: number;
  inspectedBy?: number | null;
  result?: string;
  disposition?: string;
  remark?: string;
}

export const RETURN_TYPE_LABEL: Record<string, string> = {
  QUALITY: '质量问题',
  WRONG_ITEM: '错发漏发',
  DAMAGE: '运输破损',
  CUSTOMER: '客户原因',
  OTHER: '其他',
};

export const REQUEST_STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_APPROVAL: '待审批',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  EXECUTING: '执行中',
  RECEIVED: '已收货',
  INSPECTING: '质检中',
  PROCESSED: '已处置',
  REFUNDED: '已退费',
  CLOSED: '已关闭',
};

export const RETURN_ORDER_STATUS_LABEL: Record<string, string> = {
  PENDING_RECEIVE: '待收货',
  RECEIVED: '已收货',
  INSPECTING: '质检中',
  RESTOCKED: '已退库',
  REPAIRED: '已翻新',
  SCRAPPED: '已报废',
  CLOSED: '已关单',
};

export const portalReverseService = {
  async myRequests(): Promise<PortalReturnRequest[]> {
    const r = await http.get<ApiResponse<PortalReturnRequest[]>>('/customer/reverse/requests');
    return r.data.data;
  },

  async myRequest(id: number): Promise<PortalReturnRequest> {
    const r = await http.get<ApiResponse<PortalReturnRequest>>(`/customer/reverse/requests/${id}`);
    return r.data.data;
  },

  async myOrder(id: number): Promise<PortalReturnOrder> {
    const r = await http.get<ApiResponse<PortalReturnOrder>>(`/customer/reverse/orders/${id}`);
    return r.data.data;
  },

  /** 4.40 — 逆向单的质检处置记录；服务端按申请归属校验，跨客户返回 403。 */
  async myInspections(orderId: number): Promise<PortalInspection[]> {
    const r = await http.get<ApiResponse<PortalInspection[]>>(
      `/customer/reverse/orders/${orderId}/inspections`,
    );
    return r.data.data;
  },
};
