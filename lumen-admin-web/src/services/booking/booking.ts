/**
 * Lumen Admin — 订舱 service (Iteration 4.22).
 *
 * 后端：`lumen-booking` 的 `BookingController`（`/api/v1/bookings`）。
 * 本迭代给后端补了 `GET /bookings`（T1）：此前只有 `get` 与 8 个动作方法，
 * 管理端列表页没有数据源。
 *
 * 后端动作接参口径（`Map<String,Object>`）：`acknowledge` 取 `confirmNo`、
 * `allocate` 取 `allocatedSpace`、`return`/`amend`/`cancel` 取 `reason`。
 *
 * 权限（V48）：只读 `booking:view`；动作 `booking:create|submit|acknowledge|confirm|allocate|return|amend|cancel`。
 */

import { request } from '@/services/request';

/** `BookingDtos.CargoView` 镜像。 */
export interface BookingCargoView {
  id?: number;
  containerNo?: string;
  containerTypeCode?: string;
  qty?: number;
  weightKg?: number;
  volumeCbm?: number;
  cargoDesc?: string;
  isDangerous?: boolean;
  unNo?: string;
}

/** `BookingDtos.View` 镜像（含 4.22 追加的船名/港口/截关字段）。 */
export interface BookingView {
  id: number;
  bookingNo: string;
  orderId?: number;
  carrierId?: number;
  bookingStatus: string;
  bookingChannel?: string;
  bookingConfirmNo?: string;
  requestId?: string;
  etd?: string;
  eta?: string;
  remark?: string;
  vesselName?: string;
  voyageNo?: string;
  originPort?: string;
  destPort?: string;
  cutOffAt?: string;
  contractNo?: string;
  allocatedSpace?: string;
  cargo?: BookingCargoView[];
}

/** `BookingDtos.CargoRequest` 镜像。 */
export interface CreateBookingCargoPayload {
  containerNo?: string;
  sealNo?: string;
  containerTypeCode?: string;
  qty?: number;
  weightKg?: number;
  volumeCbm?: number;
  marks?: string;
  cargoDesc?: string;
  isDangerous?: boolean;
  unNo?: string;
  dgrNo?: string;
}

/** `BookingDtos.CreateRequest` 镜像。 */
export interface CreateBookingPayload {
  orderId: number;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  originPort?: string;
  destPort?: string;
  etd?: string;
  eta?: string;
  cutOffAt?: string;
  vgmCutOffAt?: string;
  siCutOffAt?: string;
  customsCutOffAt?: string;
  dgrCutOffAt?: string;
  bookingChannel?: string;
  contractNo?: string;
  requestId?: string;
  remark?: string;
  cargo?: CreateBookingCargoPayload[];
}

export const bookingService = {
  /** GET /bookings — 全量列表（后端无分页信封）。 */
  list: (status?: string, orderId?: number) =>
    request.get('/bookings', {
      params: {
        ...(status ? { status } : {}),
        ...(orderId !== undefined ? { orderId } : {}),
      },
    }) as unknown as Promise<BookingView[]>,

  /** GET /bookings/export — 按当前筛选导出 xlsx / pdf（4.31）。 */
  export: (format: 'xlsx' | 'pdf', query: { status?: string; orderId?: number } = {}) =>
    request.get('/bookings/export', {
      params: {
        ...(query.status && query.status.trim() ? { status: query.status } : {}),
        ...(query.orderId !== undefined ? { orderId: query.orderId } : {}),
        format,
      },
      responseType: 'blob',
    }) as unknown as Promise<Blob>,

  /** GET /bookings/{id}。 */
  get: (id: number) => request.get(`/bookings/${id}`) as unknown as Promise<BookingView>,

  /** POST /bookings — 建单（落 PENDING）。 */
  create: (payload: CreateBookingPayload) =>
    request.post('/bookings', payload) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/submit — PENDING → APPLYING 并外发渠道（同 requestId 只调一次）。 */
  submit: (id: number) => request.post(`/bookings/${id}/submit`) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/acknowledge — 回执接单，确认号必填。 */
  acknowledge: (id: number, confirmNo: string) =>
    request.post(`/bookings/${id}/acknowledge`, { confirmNo }) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/confirm — 舱位确认。 */
  confirm: (id: number) =>
    request.post(`/bookings/${id}/confirm`) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/allocate — 放舱。 */
  allocate: (id: number, allocatedSpace: string) =>
    request.post(`/bookings/${id}/allocate`, { allocatedSpace }) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/return — 退舱。`return` 是保留字，方法名用 returned。 */
  returned: (id: number, reason: string) =>
    request.post(`/bookings/${id}/return`, { reason }) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/amend — 订舱变更（主管）。 */
  amend: (id: number, reason: string) =>
    request.post(`/bookings/${id}/amend`, { reason }) as unknown as Promise<BookingView>,

  /** POST /bookings/{id}/cancel — 取消（主管）。 */
  cancel: (id: number, reason: string) =>
    request.post(`/bookings/${id}/cancel`, { reason }) as unknown as Promise<BookingView>,
};

export default bookingService;
