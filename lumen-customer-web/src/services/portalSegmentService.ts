import { http } from './http';
import type { ApiResponse } from '../types/portal';

/**
 * 4.25-T1 — 客户侧多式联运段只读 service.
 *
 * 后端 `CustomerSegmentController`（`/api/customer/segments`）三个只读 GET：
 *   GET /orders/{orderId}         — 列表（服务端按 JWT 做客户归属校验）
 *   GET /orders/{orderId}/overall — 合并状态（内部先校验归属再派生）
 *   GET /{segmentId}              — 单条详情（4.40；service 层 getOwned 校验归属）
 * 客户侧无建单/推进/交接端点，页面必须只读。
 */

export interface PortalSegmentView {
  id: number;
  segmentNoLabel?: string;
  orderId?: number;
  segmentNo?: number;
  segmentMode?: string;
  originId?: number;
  destId?: number;
  carrierId?: number;
  etd?: string;
  eta?: string;
  segmentStatus: string;
  handoverEventId?: number | null;
  requestId?: string;
  remark?: string;
}

export interface PortalOverallView {
  orderId: number;
  overallStatus?: string;
  totalSegments?: number;
  deliveredSegments?: number;
  exceptionSegments?: number;
}

export const SEGMENT_MODE_LABEL: Record<string, string> = {
  SEA: '海运',
  AIR: '空运',
  ROAD: '公路',
  RAIL: '铁路',
  INLAND: '内河',
};

export const SEGMENT_STATUS_LABEL: Record<string, string> = {
  PENDING: '待提货',
  PICKED: '已提货',
  IN_TRANSIT: '在途',
  ARRIVED: '已到港',
  DELIVERED: '已交付',
  EXCEPTION: '异常',
  CANCELLED: '已取消',
};

export const OVERALL_STATUS_LABEL: Record<string, string> = {
  PENDING: '待发运',
  PARTIAL: '部分送达',
  IN_TRANSIT: '在途中',
  DELIVERED: '全部送达',
  EXCEPTION: '存在异常',
};

export const portalSegmentService = {
  async byOrder(orderId: number): Promise<PortalSegmentView[]> {
    const r = await http.get<ApiResponse<PortalSegmentView[]>>(
      `/customer/segments/orders/${orderId}`,
    );
    return r.data.data;
  },

  /** 4.40 — 单条段详情，服务端校验当前客户归属。 */
  async detail(id: number): Promise<PortalSegmentView> {
    const r = await http.get<ApiResponse<PortalSegmentView>>(`/customer/segments/${id}`);
    return r.data.data;
  },

  async overall(orderId: number): Promise<PortalOverallView> {
    const r = await http.get<ApiResponse<PortalOverallView>>(
      `/customer/segments/orders/${orderId}/overall`,
    );
    return r.data.data;
  },
};
