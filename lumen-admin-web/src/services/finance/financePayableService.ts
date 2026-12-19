/**
 * Lumen Admin — Finance supplier-payable service (Iteration 4.45).
 *
 * Wraps backend `PayableController` at `/api/v1/finance/payables/*`:
 *   1. list(params) — GET /finance/payables?status=&supplierId=
 *   2. get(id)      — GET /finance/payables/{id}
 *   3. approve(id)  — POST /finance/payables/{id}/approve (no body)
 *   4. pay(id)      — POST /finance/payables/{id}/pay (no body)
 *   5. cancel(id, reason?) — POST /finance/payables/{id}/cancel {reason}
 *
 * Payables are created automatically by the purchase-receipt PayablePort
 * adapter (4.43) — there is no manual create endpoint.
 *
 * Per-action perms (V57 RBAC seed):
 *   finance:payable:view   — list + get
 *   finance:payable:manage — approve + pay + cancel
 */

import { request } from '@/services/request';
import type { ApiEnvelope } from '@/services/request';

import { asData } from './_util';

type R<T> = ApiEnvelope<T>;

export type PayableStatus = 'OPEN' | 'APPROVED' | 'PAID' | 'CANCELLED';

/** Mirrors `com.lumen.finance.dto.PayableDtos.View`. */
export interface SupplierPayable {
  id: number;
  payableNo: string;
  poId: number;
  supplierId?: number | null;
  amount: number;
  currencyCode: string;
  status: PayableStatus | string;
  approvedAt?: string | null;
  paidAt?: string | null;
  cancelReason?: string | null;
  remark?: string | null;
  createdAt?: string;
}

export interface ListPayablesParams {
  status?: PayableStatus | string;
  supplierId?: number;
}

/** Mirrors `com.lumen.finance.dto.PayableReversalDtos.View` (4.46). */
export interface PayableReversal {
  id: number;
  reversalNo: string;
  sourcePayableId: number;
  direction: 'REVERSE' | 'RED' | string;
  amount: number;
  currencyCode: string;
  reason?: string | null;
  operatorId?: number | null;
  createdAt?: string;
}

export const financePayableService = {
  /** GET /finance/payables — flat list (backend returns List<View>). */
  list: (params: ListPayablesParams = {}): Promise<SupplierPayable[]> =>
    asData<SupplierPayable[]>(
      request.get<R<SupplierPayable[]>>('/finance/payables', { params }),
    ),

  /** GET /finance/payables/{id} — detail. */
  get: (id: number): Promise<SupplierPayable> =>
    asData<SupplierPayable>(
      request.get<R<SupplierPayable>>(`/finance/payables/${id}`),
    ),

  /** POST /finance/payables/{id}/approve — no body. */
  approve: (id: number): Promise<SupplierPayable> =>
    asData<SupplierPayable>(
      request.post<R<SupplierPayable>>(`/finance/payables/${id}/approve`, {}),
    ),

  /** POST /finance/payables/{id}/pay — no body. */
  pay: (id: number): Promise<SupplierPayable> =>
    asData<SupplierPayable>(
      request.post<R<SupplierPayable>>(`/finance/payables/${id}/pay`, {}),
    ),

  /** POST /finance/payables/{id}/cancel — optional reason. */
  cancel: (id: number, reason?: string): Promise<SupplierPayable> =>
    asData<SupplierPayable>(
      request.post<R<SupplierPayable>>(`/finance/payables/${id}/cancel`, {
        reason,
      }),
    ),

  // ====== 4.46 — 应付冲销 / 红冲 ======

  /** POST /finance/payables/{id}/reverse — 整单冲销（PAID → REVERSED）。 */
  reverse: (id: number, reason?: string): Promise<PayableReversal> =>
    asData<PayableReversal>(
      request.post<R<PayableReversal>>(`/finance/payables/${id}/reverse`, { reason }),
    ),

  /** POST /finance/payables/{id}/red-flush — 部分红冲。 */
  redFlush: (id: number, amount: number, reason?: string): Promise<PayableReversal> =>
    asData<PayableReversal>(
      request.post<R<PayableReversal>>(`/finance/payables/${id}/red-flush`, { amount, reason }),
    ),

  /** GET /finance/payables/{id}/reversals — 冲销/红冲流水。 */
  listReversals: (id: number): Promise<PayableReversal[]> =>
    asData<PayableReversal[]>(
      request.get<R<PayableReversal[]>>(`/finance/payables/${id}/reversals`),
    ),
};
