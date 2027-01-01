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

/** 4.63 分润结算单权限码（V70 seeds 352..357）. */
export const SETTLEMENT_PERMS = {
  list: 'profit:settlement:list',
  view: 'profit:settlement:view',
  create: 'profit:settlement:create',
  confirm: 'profit:settlement:confirm',
  pay: 'profit:settlement:pay',
  cancel: 'profit:settlement:cancel',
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

// ------------------------------------------------------------------ 4.63 分润结算单

/** 结算明细行视图（`ProfitDtos.SettlementLineVO` 镜像）. */
export interface SettlementLineVO {
  id: number;
  shareItemId: number;
  snapshotId: number;
  orderId: number;
  snapshotNo: string;
  ruleId: number;
  partnerType: string;
  partnerId: number;
  shareBase: number;
  shareRate: number;
  shareAmount: number;
  currencyCode: string;
}

/** 结算单视图（`ProfitDtos.SettlementVO` 镜像；列表不带明细）. */
export interface SettlementVO {
  id: number;
  settlementNo: string;
  partnerType: string;
  partnerId: number;
  snapshotCount?: number;
  shareTotal: number;
  currencyCode?: string;
  status: string;
  confirmedAt?: string | null;
  confirmedBy?: number | null;
  paidAt?: string | null;
  paymentRef?: string | null;
  cancelReason?: string | null;
  remark?: string | null;
  createdBy?: number | null;
  createdAt?: string;
  updatedAt?: string;
  lines?: SettlementLineVO[];
}

/** 新建结算单请求（snapshotIds 可选，缺省聚合全部 COMPLETED 快照）. */
export interface CreateSettlementPayload {
  partnerType: string;
  partnerId: number;
  snapshotIds?: number[];
}

export interface ListSettlementsParams {
  pageNum?: number;
  pageSize?: number;
  status?: string;
  partnerType?: string;
  keyword?: string;
}

export const settlementService = {
  /** GET /profit/settlements — paged settlements (no line items). */
  page: (params: ListSettlementsParams = {}) =>
    asData<PageResult<SettlementVO>>(
      request.get<R<PageResult<SettlementVO>>>('/profit/settlements', { params }),
    ),

  /** GET /profit/settlements/{id} — detail incl. settlement lines. */
  get: (id: number) =>
    asData<SettlementVO>(request.get<R<SettlementVO>>(`/profit/settlements/${id}`)),

  /** POST /profit/settlements — aggregate unsettled share items into a DRAFT settlement. */
  create: (data: CreateSettlementPayload) =>
    asData<SettlementVO>(request.post<R<SettlementVO>>('/profit/settlements', data)),

  /** POST /profit/settlements/{id}/confirm — DRAFT -> CONFIRMED（对账确认）. */
  confirm: (id: number) =>
    asData<SettlementVO>(
      request.post<R<SettlementVO>>(`/profit/settlements/${id}/confirm`, {}),
    ),

  /** POST /profit/settlements/{id}/pay — CONFIRMED -> PAID（登记付款，paymentRef 必填）. */
  pay: (id: number, paymentRef: string) =>
    asData<SettlementVO>(
      request.post<R<SettlementVO>>(`/profit/settlements/${id}/pay`, { paymentRef }),
    ),

  /** POST /profit/settlements/{id}/cancel — DRAFT/CONFIRMED -> CANCELLED（释放明细）. */
  cancel: (id: number, reason: string) =>
    asData<SettlementVO>(
      request.post<R<SettlementVO>>(`/profit/settlements/${id}/cancel`, { reason }),
    ),
};
