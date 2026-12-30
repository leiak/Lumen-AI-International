/**
 * Profit allocation service (Iteration 4.56).
 *
 * Wraps the backend profit controllers at `/api/v1/profit/*`:
 *   /cost-items       成本归集（列表 / 录入）
 *   /share-rules      分润规则（列表 / 新建 / 停用）
 *   /snapshots        利润快照（列表 / 详情 / 创建 / 核算）
 * 口径：收入=委托单 RECEIVABLE 暂估净额；成本=成本行本币合计；
 * 公共成本与收入按 EQUAL/CUSTOM 最大余数法分摊到段；分润基数=max(毛利,0)。
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes for profit allocations (V66 seeds). */
export const PROFIT_PERMS = {
  costList: 'profit:cost:list',
  costCreate: 'profit:cost:create',
  ruleList: 'profit:rule:list',
  ruleCreate: 'profit:rule:create',
  ruleDisable: 'profit:rule:disable',
  snapshotList: 'profit:snapshot:list',
  snapshotView: 'profit:snapshot:view',
  snapshotCreate: 'profit:snapshot:create',
  snapshotCompute: 'profit:snapshot:compute',
} as const;

export interface CostItemVO {
  id: number;
  tenantId?: number;
  costNo: string;
  orderId: number;
  segmentId?: number | null;
  costType: string;
  amount: number;
  currencyCode: string;
  exchangeRate: number;
  baseAmount: number;
  remark?: string | null;
  createdAt?: string;
  updatedAt?: string;
}

export interface CreateCostItemRequest {
  orderId: number;
  segmentId?: number | null;
  costType: string;
  amount: number;
  currencyCode?: string;
  exchangeRate?: number;
  remark?: string;
}

export interface ListCostItemsParams {
  pageNum?: number;
  pageSize?: number;
  orderId?: number;
  costType?: string;
}

export interface ShareRuleVO {
  id: number;
  tenantId?: number;
  ruleName: string;
  partnerType: string;
  partnerId: number;
  shareRate: number;
  status: string;
  remark?: string | null;
  createdAt?: string;
  updatedAt?: string;
}

export interface CreateShareRuleRequest {
  ruleName: string;
  partnerType: string;
  partnerId: number;
  shareRate: number;
  remark?: string;
}

export interface ListShareRulesParams {
  pageNum?: number;
  pageSize?: number;
  status?: string;
  partnerType?: string;
  keyword?: string;
}

export interface ShareWeight {
  segmentId: number;
  weight: number;
}

export interface AllocationItemVO {
  id: number;
  snapshotId?: number;
  segmentId: number;
  segmentNoLabel?: string | null;
  segmentMode: string;
  basisValue: number;
  ratio: number;
  revenueAllocated: number;
  directCost: number;
  sharedCost: number;
  costAllocated: number;
  grossProfit: number;
}

export interface ShareItemVO {
  id: number;
  snapshotId?: number;
  ruleId: number;
  partnerType: string;
  partnerId: number;
  shareBase: number;
  shareRate: number;
  shareAmount: number;
}

export interface SnapshotVO {
  id: number;
  tenantId?: number;
  snapshotNo: string;
  orderId: number;
  snapshotVersion: number;
  basis: string;
  status: string;
  revenueAmount: number;
  costAmount: number;
  grossProfit: number;
  grossMarginPct: number;
  shareTotal: number;
  retainedProfit: number;
  currencyCode: string;
  fxRate: number;
  basisDetail?: string | null;
  failReason?: string | null;
  computedAt?: string | null;
  remark?: string | null;
  createdAt?: string;
  updatedAt?: string;
  allocationItems?: AllocationItemVO[] | null;
  shareItems?: ShareItemVO[] | null;
}

export interface CreateSnapshotRequest {
  orderId: number;
  basis: string;
  shares?: ShareWeight[];
  remark?: string;
}

export interface ListSnapshotsParams {
  pageNum?: number;
  pageSize?: number;
  status?: string;
  orderId?: number;
  keyword?: string;
}

export const profitService = {
  /** GET /profit/cost-items — paged cost items. */
  listCostItems: (params: ListCostItemsParams = {}) =>
    asData<PageResult<CostItemVO>>(
      request.get<R<PageResult<CostItemVO>>>('/profit/cost-items', { params }),
    ),

  /** POST /profit/cost-items — record a cost item. */
  createCostItem: (data: CreateCostItemRequest) =>
    asData<CostItemVO>(request.post<R<CostItemVO>>('/profit/cost-items', data)),

  /** GET /profit/share-rules — paged share rules. */
  listShareRules: (params: ListShareRulesParams = {}) =>
    asData<PageResult<ShareRuleVO>>(
      request.get<R<PageResult<ShareRuleVO>>>('/profit/share-rules', { params }),
    ),

  /** POST /profit/share-rules — create an ACTIVE rule. */
  createShareRule: (data: CreateShareRuleRequest) =>
    asData<ShareRuleVO>(request.post<R<ShareRuleVO>>('/profit/share-rules', data)),

  /** POST /profit/share-rules/{id}/disable — ACTIVE -> DISABLED. */
  disableShareRule: (id: number) =>
    asData<ShareRuleVO>(
      request.post<R<ShareRuleVO>>(`/profit/share-rules/${id}/disable`, {}),
    ),

  /** GET /profit/snapshots — paged snapshots (no line items). */
  listSnapshots: (params: ListSnapshotsParams = {}) =>
    asData<PageResult<SnapshotVO>>(
      request.get<R<PageResult<SnapshotVO>>>('/profit/snapshots', { params }),
    ),

  /** GET /profit/snapshots/{id} — detail incl. allocation / share items. */
  getSnapshot: (id: number) =>
    asData<SnapshotVO>(request.get<R<SnapshotVO>>(`/profit/snapshots/${id}`)),

  /** POST /profit/snapshots — create a PENDING snapshot. */
  createSnapshot: (data: CreateSnapshotRequest) =>
    asData<SnapshotVO>(request.post<R<SnapshotVO>>('/profit/snapshots', data)),

  /** POST /profit/snapshots/{id}/compute — PENDING -> COMPLETED/FAILED. */
  computeSnapshot: (id: number) =>
    asData<SnapshotVO>(
      request.post<R<SnapshotVO>>(`/profit/snapshots/${id}/compute`, {}),
    ),
};
