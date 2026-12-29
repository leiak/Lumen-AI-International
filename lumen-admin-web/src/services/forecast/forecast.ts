/**
 * Demand Forecast service (Iteration 4.55).
 *
 * Wraps the backend ForecastRunController at `/api/v1/forecast/runs/*`.
 * State machine:
 *   PENDING -> RUNNING -> COMPLETED / FAILED
 *   COMPLETED -> RECALIBRATED.
 * 货量预测：数据源为委托单（按创建时间归期），SMA + 置信区间 + 阈值预警。
 */

import { request } from '@/services/request';
import type { ApiEnvelope, PageResult } from '@/services/request';

/** Local alias for backend `R<T>` envelope. */
type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

/** Backend permission codes for forecast runs (V65 seeds). */
export const FORECAST_PERMS = {
  list: 'forecast:run:list',
  view: 'forecast:run:view',
  create: 'forecast:run:create',
  execute: 'forecast:run:execute',
  recalibrate: 'forecast:run:recalibrate',
} as const;

/** Mirrors `ForecastDtos.ItemVO`. */
export interface ForecastItemVO {
  id: number;
  tenantId?: number;
  runId?: number;
  periodIndex: number;
  periodStart: string;
  periodEnd: string;
  forecastQty: number;
  lowerBound: number;
  upperBound: number;
  actualQty?: number | null;
  absError?: number | null;
  alertFlag?: boolean;
  createdAt?: string;
  updatedAt?: string;
}

/** Mirrors `ForecastDtos.RunVO` (items only populated on detail / execute / recalibrate). */
export interface ForecastRunVO {
  id: number;
  tenantId?: number;
  runNo: string;
  forecastType?: string;
  dimensionType: string;
  dimensionKey?: string | null;
  granularity: string;
  lookbackPeriods: number;
  horizonPeriods: number;
  confidencePct: number;
  alertThreshold?: number | null;
  asOfDate: string;
  status: string;
  failReason?: string | null;
  mape?: number | null;
  startedAt?: string;
  completedAt?: string;
  recalibratedAt?: string;
  remark?: string;
  createdAt?: string;
  updatedAt?: string;
  items?: ForecastItemVO[];
}

/** Mirrors `ForecastDtos.CreateRunRequest`. */
export interface CreateForecastRunRequest {
  dimensionType: string;
  dimensionKey?: string;
  granularity: string;
  lookbackPeriods: number;
  horizonPeriods: number;
  confidencePct: number;
  alertThreshold?: number;
  asOfDate?: string;
  remark?: string;
}

/** Query params for `list`. */
export interface ListForecastRunsParams {
  pageNum?: number;
  pageSize?: number;
  status?: string;
  dimensionType?: string;
  keyword?: string;
}

export const forecastRunService = {
  /** GET /forecast/runs — paged list (no items). */
  list: (params: ListForecastRunsParams = {}) =>
    asData<PageResult<ForecastRunVO>>(
      request.get<R<PageResult<ForecastRunVO>>>('/forecast/runs', { params }),
    ),

  /** GET /forecast/runs/{id} — detail incl. items. */
  get: (id: number) =>
    asData<ForecastRunVO>(request.get<R<ForecastRunVO>>(`/forecast/runs/${id}`)),

  /** POST /forecast/runs — create PENDING run. */
  create: (data: CreateForecastRunRequest) =>
    asData<ForecastRunVO>(request.post<R<ForecastRunVO>>('/forecast/runs', data)),

  /** POST /forecast/runs/{id}/execute — PENDING -> COMPLETED (or FAILED). */
  execute: (id: number) =>
    asData<ForecastRunVO>(
      request.post<R<ForecastRunVO>>(`/forecast/runs/${id}/execute`, {}),
    ),

  /** POST /forecast/runs/{id}/recalibrate — COMPLETED -> RECALIBRATED. */
  recalibrate: (id: number) =>
    asData<ForecastRunVO>(
      request.post<R<ForecastRunVO>>(`/forecast/runs/${id}/recalibrate`, {}),
    ),
};
