import { http } from './http';
import type {
  ApiResponse, SupplierLoginRequest, SupplierLoginResponse,
  ContractView, OrderView, PayableView,
} from '../types/supplier';

/** 4.48 供应商门户 service：认证 + 三个只读端点。 */
export const supplierAuthService = {
  login: async (req: SupplierLoginRequest): Promise<SupplierLoginResponse> => {
    const r = await http.post<ApiResponse<SupplierLoginResponse>>('/auth/supplier/login', req);
    return r.data.data;
  },
  selectSupplier: async (userId: number, supplierId: number): Promise<SupplierLoginResponse> => {
    const r = await http.post<ApiResponse<SupplierLoginResponse>>('/auth/supplier/select-supplier', {
      userId, supplierId,
    });
    return r.data.data;
  },
};

export const supplierPortalService = {
  listContracts: async (status?: string): Promise<ContractView[]> => {
    const r = await http.get<ApiResponse<ContractView[]>>('/supplier/contracts', {
      params: { status },
    });
    return r.data.data;
  },
  listOrders: async (status?: string): Promise<OrderView[]> => {
    const r = await http.get<ApiResponse<OrderView[]>>('/supplier/orders', { params: { status } });
    return r.data.data;
  },
  listPayables: async (status?: string): Promise<PayableView[]> => {
    const r = await http.get<ApiResponse<PayableView[]>>('/supplier/payables', { params: { status } });
    return r.data.data;
  },
};
