import { http } from './http';
import type { ApiResponse } from '../types/portal';
import type {
  FreightOrderCreateRequest,
  FreightOrderDetail,
  FreightOrderListQuery,
  FreightOrderPageData,
  FreightOrderRow,
  FreightOrderUpdateRequest,
} from '../types/freightOrder';

/**
 * 4.6 / 4.7 — 门户端货运委托单 service。
 *
 * 后端: `lumen-parent/lumen-customer/.../controller/PortalFreightOrderController.java`
 * 路径前缀 `/api/customer/freight-order`, 6 个端点。
 *
 * http baseURL 是 "/api", 所以下面的路径**不带** /api 前缀。
 *
 * 与既有 `/customer/order` (城配单) **完全分开** —— 两个业务互不影响。
 *
 * <p><b>409 有两种, 别按单一 409 硬编码文案</b> (4.7 登记的已知项):
 * ① **编辑闸** —— `ORDER_NOT_EDITABLE` = **409_102**。4.8 起它有**两个子情形**,
 *    消息**不一样** (门户自助编辑要求「DRAFT **且门户自建**」两个条件):
 *    - **状态闸** —— 「当前状态 X 不可自助编辑」(状态不在 `PORTAL_EDITABLE_STATES`, 即不是 DRAFT);
 *    - **来源闸** —— 「该委托单由我方代建, 无法自助编辑, 请联系客服修改」(建单来源不是 PORTAL)。
 *    (`PUT /{id}` 撞到)
 * ② **撤单闸** —— `STATE_TRANSITION_INVALID` = **409_101**「当前状态不允许该操作」
 *    (`POST /{id}/cancel` 撞到: 当前态不在可撤单集合里)。
 * 两个码各自贴切 (一个是「这张单现在不能编辑」, 一个是「这个状态不允许做撤单这个
 * 动作」), 后端本轮**不合并** —— 前端也别合成一条文案: 统一它们要动后端的码位表。
 */

const BASE = '/customer/freight-order';

export const portalFreightOrderService = {
  /** 1. 我的委托单列表 (后端按 JWT 里的客户过滤; 支持 status / orderNo 过滤)。 */
  async list(query: FreightOrderListQuery): Promise<FreightOrderPageData> {
    const r = await http.get<ApiResponse<FreightOrderPageData>>(BASE, {
      params: query,
    });
    return r.data.data;
  },

  /** 2. 详情 (跨客户 → 404)。 */
  async detail(id: number): Promise<FreightOrderDetail> {
    const r = await http.get<ApiResponse<FreightOrderDetail>>(`${BASE}/${id}`);
    return r.data.data;
  },

  /** 3. 下单 (落 DRAFT)。 */
  async create(req: FreightOrderCreateRequest): Promise<FreightOrderRow> {
    const r = await http.post<ApiResponse<FreightOrderRow>>(BASE, req);
    return r.data.data;
  },

  /** 4. 确认 (PENDING_CONFIRM → CONFIRMED)。 */
  async confirm(id: number): Promise<FreightOrderDetail> {
    const r = await http.post<ApiResponse<FreightOrderDetail>>(
      `${BASE}/${id}/confirm`
    );
    return r.data.data;
  },

  /** 5. 取消 (DRAFT / PENDING_CONFIRM → CANCELLED), 必须带原因。 */
  async cancel(id: number, reason: string): Promise<FreightOrderDetail> {
    const r = await http.post<ApiResponse<FreightOrderDetail>>(
      `${BASE}/${id}/cancel`,
      { reason }
    );
    return r.data.data;
  },

  /**
   * 6. 自助编辑 (门户端是「DRAFT **且门户自建**」才可编辑 —— 状态闸 + 来源闸;
   *    跨客户 → 404)。
   */
  async update(id: number, req: FreightOrderUpdateRequest): Promise<FreightOrderDetail> {
    const r = await http.put<ApiResponse<FreightOrderDetail>>(`${BASE}/${id}`, req);
    return r.data.data;
  },
};
