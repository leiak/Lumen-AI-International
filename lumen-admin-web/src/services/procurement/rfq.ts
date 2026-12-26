/**
 * Lumen Admin — Procurement RFQ & multi-round quotation service (Iteration 4.52).
 *
 * Wraps backend `RfqController` at `/api/v1/procurement/rfqs/*`:
 *   GET  /procurement/rfqs?status=
 *   GET  /procurement/rfqs/{id} | /{id}/quotes | /{id}/compare
 *   POST /procurement/rfqs
 *   POST /procurement/rfqs/{id}/open | /quotes | /quotes/{quoteId}/withdraw
 *        | /close-round | /next-round | /award | /cancel | /convert-to-po
 *
 * Per-action perms (V63 RBAC seed):
 *   purchase:rfq:view   — list + get + quotes + compare
 *   purchase:rfq:manage — create + all state transitions
 */

import { request } from '@/services/request';
import type { ApiEnvelope } from '@/services/request';

type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

export type RfqStatus = 'DRAFT' | 'OPEN' | 'CLOSED' | 'AWARDED' | 'CANCELLED' | string;
export type QuoteStatus = 'SUBMITTED' | 'WITHDRAWN' | 'AWARDED' | 'NOT_AWARDED' | string;

export interface RfqItem {
  id?: number;
  sku: string;
  itemName?: string | null;
  qty: number | string;
  uom?: string | null;
}

export interface Rfq {
  id: number;
  rfqNo: string;
  title: string;
  prId?: number | null;
  currencyCode: string;
  currentRound: number;
  deadline?: string | null;
  rfqStatus: RfqStatus;
  awardedQuoteId?: number | null;
  awardedSupplierId?: number | null;
  awardedAmount?: number | string | null;
  poId?: number | null;
  cancelReason?: string | null;
  remark?: string | null;
  createdAt?: string | null;
  items: RfqItem[];
  supplierIds: number[];
}

export interface RfqQuoteItem {
  id?: number;
  sku: string;
  itemName?: string | null;
  qty: number | string;
  unitPrice: number | string;
  amount: number | string;
  uom?: string | null;
}

export interface RfqQuote {
  id: number;
  rfqId: number;
  roundNo: number;
  supplierId: number;
  totalAmount: number | string;
  currencyCode: string;
  leadDays?: number | null;
  validUntil?: string | null;
  quoteStatus: QuoteStatus;
  revision: number;
  remark?: string | null;
  submittedAt?: string | null;
  items: RfqQuoteItem[];
}

export interface CompareRow {
  rank: number | null;
  quoteId: number;
  supplierId: number;
  totalAmount: number | string;
  leadDays?: number | null;
  validUntil?: string | null;
  quoteStatus: QuoteStatus;
  revision: number;
}

export interface CompareResult {
  rfqId: number;
  roundNo: number;
  rows: CompareRow[];
}

export interface CreateRfqPayload {
  title: string;
  prId?: number;
  currencyCode?: string;
  deadline?: string;
  remark?: string;
  items: Array<{ sku: string; itemName?: string; qty: number; uom?: string }>;
  supplierIds: number[];
}

export interface SubmitQuotePayload {
  supplierId: number;
  leadDays?: number;
  validUntil?: string;
  remark?: string;
  items: Array<{ sku: string; unitPrice: number }>;
}

export const rfqService = {
  list: (params: { status?: string } = {}): Promise<Rfq[]> =>
    asData<Rfq[]>(request.get<R<Rfq[]>>('/procurement/rfqs', { params })),

  get: (id: number): Promise<Rfq> =>
    asData<Rfq>(request.get<R<Rfq>>(`/procurement/rfqs/${id}`)),

  quotes: (id: number, params: { roundNo?: number; supplierId?: number } = {}): Promise<RfqQuote[]> =>
    asData<RfqQuote[]>(request.get<R<RfqQuote[]>>(`/procurement/rfqs/${id}/quotes`, { params })),

  compare: (id: number, roundNo?: number): Promise<CompareResult> =>
    asData<CompareResult>(
      request.get<R<CompareResult>>(`/procurement/rfqs/${id}/compare`, {
        params: roundNo != null ? { roundNo } : {},
      }),
    ),

  create: (payload: CreateRfqPayload): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>('/procurement/rfqs', payload)),

  open: (id: number): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/open`, {})),

  submitQuote: (id: number, payload: SubmitQuotePayload): Promise<RfqQuote> =>
    asData<RfqQuote>(request.post<R<RfqQuote>>(`/procurement/rfqs/${id}/quotes`, payload)),

  withdrawQuote: (id: number, quoteId: number): Promise<RfqQuote> =>
    asData<RfqQuote>(
      request.post<R<RfqQuote>>(`/procurement/rfqs/${id}/quotes/${quoteId}/withdraw`, {}),
    ),

  closeRound: (id: number): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/close-round`, {})),

  nextRound: (id: number): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/next-round`, {})),

  award: (id: number, quoteId: number): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/award`, { quoteId })),

  cancel: (id: number, reason?: string): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/cancel`, { reason })),

  convertToPo: (id: number): Promise<Rfq> =>
    asData<Rfq>(request.post<R<Rfq>>(`/procurement/rfqs/${id}/convert-to-po`, {})),
};
