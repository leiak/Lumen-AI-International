/**
 * WMS Inventory Move Order service (Iteration 4.54).
 *
 * Wraps the backend InventoryMoveController at `/api/v1/wms/move-orders/*`.
 * State machine:
 *   DRAFT -> DONE (execute, atomic stock transfer)
 *   DRAFT -> CANCELLED.
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes for move orders (V64 seeds). */
export const MOVE_PERMS = {
  list: 'wms:move:list',
  create: 'wms:move:create',
  update: 'wms:move:update',
  execute: 'wms:move:execute',
  cancel: 'wms:move:cancel',
} as const;

/** Mirrors `MoveOrderVO` (lines only populated on detail). */
export interface MoveOrderVO {
  id: number;
  tenantId?: number;
  moveNo: string;
  warehouseId: number;
  status: string;
  reason?: string;
  remark?: string;
  executedAt?: string;
  cancelledAt?: string;
  createdAt?: string;
  updatedAt?: string;
  lines?: MoveLineVO[];
}

/** Mirrors `MoveLineVO`. */
export interface MoveLineVO {
  id?: number;
  tenantId?: number;
  moveId?: number;
  lineNo?: number;
  itemId: number;
  fromLocationId: number;
  toLocationId: number;
  qty: number;
  createdAt?: string;
  updatedAt?: string;
}

/** Mirrors `MoveLineInput`. */
export interface MoveLineInput {
  itemId: number;
  fromLocationId: number;
  toLocationId: number;
  qty: number;
}

/** Mirrors `CreateMoveRequest`. */
export interface CreateMoveRequest {
  warehouseId: number;
  reason?: string;
  remark?: string;
  lines: MoveLineInput[];
}

/** Mirrors `UpdateMoveRequest`. */
export interface UpdateMoveRequest {
  reason?: string;
  remark?: string;
  lines?: MoveLineInput[];
}

/** Query params for `list`. */
export interface ListMoveOrdersParams {
  pageNum?: number;
  pageSize?: number;
  keyword?: string;
  warehouseId?: number;
  status?: string;
}

export const moveOrderService = {
  /** GET /wms/move-orders — paged list. */
  list: (params: ListMoveOrdersParams = {}) =>
    asData<PageResult<MoveOrderVO>>(
      request.get<R<PageResult<MoveOrderVO>>>('/wms/move-orders', { params }),
    ),

  /** GET /wms/move-orders/{id} — detail incl. lines. */
  get: (id: number) =>
    asData<MoveOrderVO>(request.get<R<MoveOrderVO>>(`/wms/move-orders/${id}`)),

  /** POST /wms/move-orders — create DRAFT with lines. */
  create: (data: CreateMoveRequest) =>
    asData<MoveOrderVO>(request.post<R<MoveOrderVO>>('/wms/move-orders', data)),

  /** PUT /wms/move-orders/{id} — update DRAFT head / replace lines. */
  update: (id: number, data: UpdateMoveRequest) =>
    asData<MoveOrderVO>(
      request.put<R<MoveOrderVO>>(`/wms/move-orders/${id}`, data),
    ),

  /** DELETE /wms/move-orders/{id} — delete DRAFT. */
  remove: (id: number) =>
    asData<void>(request.delete<R<void>>(`/wms/move-orders/${id}`)),

  /** POST /wms/move-orders/{id}/execute — DRAFT -> DONE (stock transfer). */
  execute: (id: number) =>
    asData<MoveOrderVO>(
      request.post<R<MoveOrderVO>>(`/wms/move-orders/${id}/execute`, {}),
    ),

  /** POST /wms/move-orders/{id}/cancel — DRAFT -> CANCELLED. */
  cancel: (id: number) =>
    asData<MoveOrderVO>(
      request.post<R<MoveOrderVO>>(`/wms/move-orders/${id}/cancel`, {}),
    ),
};
