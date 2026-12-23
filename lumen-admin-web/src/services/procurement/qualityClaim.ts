/**
 * Lumen Admin — Procurement quality claim service (Iteration 4.50).
 *
 * Wraps backend `QualityClaimController` at `/api/v1/procurement/quality-claims/*`:
 *   GET  /procurement/quality-claims?status=&supplierId=
 *   GET  /procurement/quality-claims/{id}
 *   POST /procurement/quality-claims
 *   POST /procurement/quality-claims/{id}/submit|approve|reject|settle
 *
 * Per-action perms (V61 RBAC seed):
 *   purchase:quality_claim:view   — list + get
 *   purchase:quality_claim:manage — create + submit + approve + reject + settle
 */

import { request } from '@/services/request';
import type { ApiEnvelope } from '@/services/request';

type R<T> = ApiEnvelope<T>;

/** request.ts interceptor unwraps `R<T>`; erase the AxiosResponse<T> type layer. */
async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

export type QualityClaimStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'SETTLED' | 'REJECTED';

/** Mirrors `com.lumen.procurement.dto.QualityClaimDtos.View`. */
export interface QualityClaim {
  id: number;
  claimNo: string;
  poId: number;
  supplierId?: number | null;
  payableId?: number | null;
  sku: string;
  itemName?: string | null;
  qualityStatus?: string | null;
  claimQty?: number | string | null;
  unitPrice?: number | string | null;
  penaltyRate?: number | string | null;
  claimAmount?: number | string | null;
  currencyCode?: string | null;
  reason?: string | null;
  status: QualityClaimStatus | string;
  rejectReason?: string | null;
  submittedAt?: string | null;
  approvedAt?: string | null;
  settledAt?: string | null;
  createdAt?: string | null;
}

export interface ListQualityClaimsParams {
  status?: QualityClaimStatus | string;
  supplierId?: number;
}

export interface CreateQualityClaimPayload {
  poId: number;
  sku: string;
  penaltyRate: number;
  reason?: string;
}

export const qualityClaimService = {
  /** GET /procurement/quality-claims — flat list (backend returns List<View>). */
  list: (params: ListQualityClaimsParams = {}): Promise<QualityClaim[]> =>
    asData<QualityClaim[]>(
      request.get<R<QualityClaim[]>>('/procurement/quality-claims', { params }),
    ),

  /** GET /procurement/quality-claims/{id} — detail. */
  get: (id: number): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.get<R<QualityClaim>>(`/procurement/quality-claims/${id}`),
    ),

  /** POST /procurement/quality-claims — create DRAFT claim for an unqualified/replace line. */
  create: (payload: CreateQualityClaimPayload): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.post<R<QualityClaim>>('/procurement/quality-claims', payload),
    ),

  /** POST /procurement/quality-claims/{id}/submit — DRAFT → SUBMITTED. */
  submit: (id: number): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.post<R<QualityClaim>>(`/procurement/quality-claims/${id}/submit`, {}),
    ),

  /** POST /procurement/quality-claims/{id}/approve — SUBMITTED → APPROVED. */
  approve: (id: number): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.post<R<QualityClaim>>(`/procurement/quality-claims/${id}/approve`, {}),
    ),

  /** POST /procurement/quality-claims/{id}/reject — SUBMITTED|APPROVED → REJECTED. */
  reject: (id: number, reason?: string): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.post<R<QualityClaim>>(`/procurement/quality-claims/${id}/reject`, { reason }),
    ),

  /** POST /procurement/quality-claims/{id}/settle — APPROVED → SETTLED (redFlush payable). */
  settle: (id: number): Promise<QualityClaim> =>
    asData<QualityClaim>(
      request.post<R<QualityClaim>>(`/procurement/quality-claims/${id}/settle`, {}),
    ),
};
