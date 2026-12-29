/**
 * WMS Pick Wave service (Iteration 4.54).
 *
 * Wraps the backend PickWaveController at `/api/v1/wms/pick-waves/*`.
 * State machine:
 *   PENDING -> PICKING -> COMPLETED
 *   PENDING -> CANCELLED.
 * Tasks are generated per outbound line (qty = remaining); picking delegates
 * to `OutboundService.pickLine` (stock deduct / lock release / REVIEW flip).
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes for pick waves (V64 seeds). */
export const WAVE_PERMS = {
  list: 'wms:wave:list',
  create: 'wms:wave:create',
  pick: 'wms:wave:pick',
  cancel: 'wms:wave:cancel',
} as const;

/** Mirrors `PickWaveVO` (tasks only populated on detail). */
export interface PickWaveVO {
  id: number;
  tenantId?: number;
  waveNo: string;
  warehouseId: number;
  status: string;
  taskCount?: number;
  remark?: string;
  startedAt?: string;
  completedAt?: string;
  cancelledAt?: string;
  createdAt?: string;
  updatedAt?: string;
  tasks?: PickTaskVO[];
}

/** Mirrors `PickTaskVO`. */
export interface PickTaskVO {
  id: number;
  tenantId?: number;
  waveId?: number;
  outboundNoteId: number;
  outboundLineId: number;
  warehouseId?: number;
  locationId?: number;
  itemId?: number;
  qty: number;
  pickedQty: number;
  status: string;
  pickedAt?: string;
  seqNo?: number;
  createdAt?: string;
  updatedAt?: string;
}

/** Mirrors `CreateWaveRequest`. */
export interface CreateWaveRequest {
  warehouseId: number;
  noteIds: number[];
  remark?: string;
}

/** Mirrors `PickTaskRequest`. */
export interface PickTaskRequest {
  qty: number;
}

/** Query params for `list`. */
export interface ListPickWavesParams {
  pageNum?: number;
  pageSize?: number;
  keyword?: string;
  warehouseId?: number;
  status?: string;
}

export const pickWaveService = {
  /** GET /wms/pick-waves — paged list. */
  list: (params: ListPickWavesParams = {}) =>
    asData<PageResult<PickWaveVO>>(
      request.get<R<PageResult<PickWaveVO>>>('/wms/pick-waves', { params }),
    ),

  /** GET /wms/pick-waves/{id} — detail incl. tasks. */
  get: (id: number) =>
    asData<PickWaveVO>(request.get<R<PickWaveVO>>(`/wms/pick-waves/${id}`)),

  /** POST /wms/pick-waves — create wave from PICKING outbound notes. */
  create: (data: CreateWaveRequest) =>
    asData<PickWaveVO>(request.post<R<PickWaveVO>>('/wms/pick-waves', data)),

  /** POST /wms/pick-waves/{waveId}/tasks/{taskId}/pick — pick a task qty. */
  pickTask: (waveId: number, taskId: number, data: PickTaskRequest) =>
    asData<PickWaveVO>(
      request.post<R<PickWaveVO>>(
        `/wms/pick-waves/${waveId}/tasks/${taskId}/pick`,
        data,
      ),
    ),

  /** POST /wms/pick-waves/{id}/cancel — PENDING -> CANCELLED. */
  cancel: (id: number) =>
    asData<PickWaveVO>(
      request.post<R<PickWaveVO>>(`/wms/pick-waves/${id}/cancel`, {}),
    ),
};
