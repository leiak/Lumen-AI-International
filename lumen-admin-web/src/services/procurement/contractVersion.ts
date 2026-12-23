/**
 * Lumen Admin — Procurement contract e-sign & versioning service (Iteration 4.51).
 *
 * Wraps backend `ContractVersionController` at `/api/v1/procurement/contract-versions/*`:
 *   GET  /procurement/contract-versions?contractId=&status=
 *   GET  /procurement/contract-versions/{id}|/signatures|/digest
 *   POST /procurement/contract-versions/init|/{contractId}/amend
 *        |/{id}/submit|sign|activate|void
 *
 * Per-action perms (V62 RBAC seed):
 *   purchase:contract_version:view — list + get + signatures + digest
 *   purchase:contract_version:sign — init + amend + submit + sign + activate + void
 */

import { request } from '@/services/request';
import type { ApiEnvelope } from '@/services/request';

type R<T> = ApiEnvelope<T>;

async function asData<T>(p: Promise<unknown>): Promise<T> {
  return (await p) as T;
}

export interface ContractVersion {
  id: number;
  contractId: number;
  versionNo: number;
  contractAmount: number | string;
  currencyCode: string;
  validFrom: string;
  validTo: string;
  terms?: string | null;
  changeReason?: string | null;
  status: 'DRAFT' | 'SIGNING' | 'SIGNED' | 'ACTIVE' | 'SUPERSEDED' | 'VOID' | string;
  signingDigest?: string | null;
  signatureCount?: number;
  signedAt?: string | null;
  activatedAt?: string | null;
  createdAt?: string | null;
}

export interface ContractSignature {
  id: number;
  contractVersionId: number;
  signerRole: 'BUYER' | 'SUPPLIER' | string;
  signerName: string;
  signatureRef?: string | null;
  signedDigest: string;
  signedAt?: string | null;
}

export interface DigestView {
  contractVersionId: number;
  digest: string;
}

export interface ListContractVersionsParams {
  contractId?: number;
  status?: ContractVersion['status'];
}

export interface InitContractPayload {
  supplierId: number;
  contractAmount: number;
  currencyCode: string;
  validFrom: string;
  validTo: string;
  terms?: string;
}

export interface AmendContractPayload {
  contractAmount: number;
  currencyCode: string;
  validFrom: string;
  validTo: string;
  terms?: string;
  changeReason?: string;
}

export interface SignContractPayload {
  signerRole: 'BUYER' | 'SUPPLIER';
  signerName: string;
  signatureRef?: string;
  expectedDigest: string;
}

export const contractVersionService = {
  list: (params: ListContractVersionsParams = {}): Promise<ContractVersion[]> =>
    asData<ContractVersion[]>(
      request.get<R<ContractVersion[]>>('/procurement/contract-versions', { params }),
    ),

  get: (id: number): Promise<ContractVersion> =>
    asData<ContractVersion>(request.get<R<ContractVersion>>(`/procurement/contract-versions/${id}`)),

  signatures: (id: number): Promise<ContractSignature[]> =>
    asData<ContractSignature[]>(
      request.get<R<ContractSignature[]>>(`/procurement/contract-versions/${id}/signatures`),
    ),

  digest: (id: number): Promise<DigestView> =>
    asData<DigestView>(request.get<R<DigestView>>(`/procurement/contract-versions/${id}/digest`)),

  init: (payload: InitContractPayload): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>('/procurement/contract-versions/init', payload),
    ),

  amend: (contractId: number, payload: AmendContractPayload): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>(`/procurement/contract-versions/${contractId}/amend`, payload),
    ),

  submit: (id: number): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>(`/procurement/contract-versions/${id}/submit`, {}),
    ),

  sign: (id: number, payload: SignContractPayload): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>(`/procurement/contract-versions/${id}/sign`, payload),
    ),

  activate: (id: number): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>(`/procurement/contract-versions/${id}/activate`, {}),
    ),

  voidVersion: (id: number): Promise<ContractVersion> =>
    asData<ContractVersion>(
      request.post<R<ContractVersion>>(`/procurement/contract-versions/${id}/void`, {}),
    ),
};
