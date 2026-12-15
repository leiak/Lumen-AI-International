import { http } from './http';
import type { ApiResponse } from '../types/portal';

/**
 * 4.25-T1 — 客户侧转运任务只读 service.
 *
 * 后端 `CustomerHandlingController` 只有 `GET /orders/{orderId}`（按 JWT 校验归属）。
 * 客户侧无工单接口、无动作端点，页面只读任务行。
 */

export interface PortalTaskView {
  id: number;
  taskNo?: string;
  orderId?: number;
  fromSegmentId?: number;
  toSegmentId?: number;
  transitHubId?: number;
  tsMode?: string;
  tsStatus: string;
  plannedAt?: string;
  actualAt?: string;
}

export const TS_MODE_LABEL: Record<string, string> = {
  TRUCK: '公路',
  RAIL: '铁路',
  AIR: '空运',
  SEA: '海运',
};

export const TS_STATUS_LABEL: Record<string, string> = {
  PENDING: '待到位',
  ARRIVED: '已到位',
  LOADING: '装卸中',
  TRANSFERRED: '已换装',
  DEPARTED: '已离场',
  EXCEPTION: '异常',
};

export const portalHandlingService = {
  async byOrder(orderId: number): Promise<PortalTaskView[]> {
    const r = await http.get<ApiResponse<PortalTaskView[]>>(
      `/customer/handling/orders/${orderId}`,
    );
    return r.data.data;
  },
};
