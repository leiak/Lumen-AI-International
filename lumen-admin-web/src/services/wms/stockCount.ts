/**
 * WMS Stock Count service (Iteration 4.54).
 *
 * Wraps the backend StockCountController at `/api/v1/wms/stock-counts/*`.
 * State machine:
 *   DRAFT -> COUNTING -> SUBMITTED -> ADJUSTED
 *                               \\-> CLOSED (zero diff only)
 *   DRAFT/COUNTING -> CANCELLED.
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes for stock counts (V64 seeds). */
export const STOCK_COUNT_PERMS = {
  list: 'wms:count:list',
  create: 'wms:count:create',
  update: 'wms:count:update',
  start: 'wms:count:start',
  submit: 'wms:count:submit',
  adjust: 'wms:count:adjust',
  close: 'wms:count:close',
  cancel: 'wms:count:cancel',
} as const;

/** Mirrors `StockCountVO` (lines only populated on detail). */
export interface StockCountVO {
  id: number;
  tenantId?: number;
  countNo: string;
  warehouseId: number;
  scopeLocationId?: number | null;
  scopeItemId?: number | null;
  status: string;
  remark?: string;
  startedAt?: string;
  submittedAt?: string;
  adjustedAt?: string;
  closedAt?: string;
  cancelledAt?: string;
  createdAt?: string;
  updatedAt?: string;
  lines?: StockCountLineVO[];
}

/** Mirrors `StockCountLineVO`. */
export interface StockCountLineVO {
  id: number;
  tenantId?: number;
  countId?: number;
  lineNo?: number;
  locationId: number;
  itemId: number;
  bookQty?: number;
  actualQty?: number | null;
  diffQty?: number | null;
  remark?: string;
  createdAt?: string;
  updatedAt?: string;
}

/** Mirrors `CreateStockCountRequest`. */
export interface CreateStockCountRequest {
  warehouseId: number;
  scopeLocationId?: number | null;
  scopeItemId?: number | null;
  remark?: string;
}

/** Mirrors `AddCountLineRequest`. */
export interface AddCountLineRequest {
  locationId: number;
  itemId?: number;
  actualQty?: number;
  remark?: string;
}

/** Mirrors `UpdateCountLineRequest`. */
export interface UpdateCountLineRequest {
  actualQty: number;
  remark?: string;
}

/** Query params for `list`. */
export interface ListStockCountsParams {
  pageNum?: number;
  pageSize?: number;
  keyword?: string;
  warehouseId?: number;
  status?: string;
}

export const stockCountService = {
  /** GET /wms/stock-counts — paged list. */
  list: (params: ListStockCountsParams = {}) =>
    asData<PageResult<StockCountVO>>(
      request.get<R<PageResult<StockCountVO>>>('/wms/stock-counts', { params }),
    ),

  /** GET /wms/stock-counts/{id} — detail incl. lines. */
  get: (id: number) =>
    asData<StockCountVO>(request.get<R<StockCountVO>>(`/wms/stock-counts/${id}`)),

  /** POST /wms/stock-counts — create DRAFT. */
  create: (data: CreateStockCountRequest) =>
    asData<StockCountVO>(request.post<R<StockCountVO>>('/wms/stock-counts', data)),

  /** POST /wms/stock-counts/{id}/start — DRAFT -> COUNTING (snapshot). */
  start: (id: number) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/start`, {}),
    ),

  /** POST /wms/stock-counts/{id}/lines — append a count line. */
  addLine: (id: number, data: AddCountLineRequest) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/lines`, data),
    ),

  /** PUT /wms/stock-counts/{id}/lines/{lineId} — record actual qty. */
  updateLine: (id: number, lineId: number, data: UpdateCountLineRequest) =>
    asData<StockCountVO>(
      request.put<R<StockCountVO>>(
        `/wms/stock-counts/${id}/lines/${lineId}`,
        data,
      ),
    ),

  /** POST /wms/stock-counts/{id}/submit — COUNTING -> SUBMITTED (diff). */
  submit: (id: number) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/submit`, {}),
    ),

  /** POST /wms/stock-counts/{id}/adjust — SUBMITTED -> ADJUSTED. */
  adjust: (id: number) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/adjust`, {}),
    ),

  /** POST /wms/stock-counts/{id}/close — SUBMITTED -> CLOSED (zero diff). */
  close: (id: number) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/close`, {}),
    ),

  /** POST /wms/stock-counts/{id}/cancel — DRAFT/COUNTING -> CANCELLED. */
  cancel: (id: number) =>
    asData<StockCountVO>(
      request.post<R<StockCountVO>>(`/wms/stock-counts/${id}/cancel`, {}),
    ),
};
