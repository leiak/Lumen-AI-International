/** 4.48 供应商门户 TypeScript 类型（对应后端 SupplierPortalDtos / ProcurementDtos / PayableDtos）. */

export interface ApiResponse<T> {
  code: number;
  message: string;
  data: T;
}

export interface SupplierLoginRequest {
  username: string;
  password: string;
}

export interface SupplierChoice {
  supplierId: number;
  supplierNo: string;
  name: string;
}

export interface SupplierLoginResponse {
  token: string | null;
  activeSupplierId: number | null;
  choices: SupplierChoice[] | null;
  userId: number;
  username: string;
  realName: string;
}

export interface ContractView {
  id: number;
  contractNo: string;
  supplierId: number;
  contractAmount: number;
  currencyCode: string;
  validFrom: string | null;
  validTo: string | null;
  terms: string | null;
  status: string;
}

export interface OrderView {
  id: number;
  poNo: string;
  prId: number;
  supplierId: number;
  contractId: number;
  poStatus: string;
  orderAmount: number;
  currencyCode: string;
  eta: string | null;
  receivedAt: string | null;
  cancelReason: string | null;
  remark: string | null;
  items: unknown[];
}

export interface PayableView {
  id: number;
  payableNo: string;
  poId: number;
  supplierId: number;
  amount: number;
  currencyCode: string;
  status: string;
  approvedAt: string | null;
  paidAt: string | null;
  cancelReason: string | null;
  remark: string | null;
  createdAt: string;
}
