/**
 * Lumen Admin — 订舱单证 service (Iteration 4.59).
 *
 * 后端：`lumen-booking` 的 `BlController` / `SiController` / `ContainerController`。
 * 4.59 新增按订舱查询的列表端点：`GET /bookings/{bookingId}/bls|sis|containers`（权限 `bl:view` / `si:view` /
 * `container:view`）。创建与状态动作端点均为 4.14 已交付（V48 权限 217–235）。
 *
 * 动作入参口径（后端接 `Map<String,Object>` 或空 body）：
 *   BL：submit/confirm 无 body；return/void `{reason}`；amend `{reason, fee}`；issue `{issueDate}`；
 *       release `{releasedTo}`；telex-release `{authorizedBy}`。
 *   SI：submit/confirm/complete 无 body；reject `{reason}`。
 *   Container：transition `{action, reason}`。
 */

import { request } from '@/services/request';

/* ============================ 提单 BL ============================ */

/** `BlDtos.CargoView` 镜像（含 4.59 追加的 5 字段）。 */
export interface BlCargoView {
  id?: number;
  marks?: string;
  cargoDesc?: string;
  pkgs?: number;
  hsCode?: string;
  pkgType?: string;
  weightKg?: number;
  volumeCbm?: number;
  cargoValue?: number;
  currencyCode?: string;
}

/** `BlDtos.View` 镜像（含 4.59 追加的 10 字段）。 */
export interface BlView {
  id: number;
  blNo: string;
  bookingId?: number;
  orderId?: number;
  blStatus: string;
  releaseType?: string;
  issueDate?: string;
  settlementConfirmed?: boolean;
  remark?: string;
  cargo?: BlCargoView[];
  blType?: string;
  freightTerm?: string;
  originalCopies?: number;
  totalPkgs?: number;
  totalWeight?: number;
  totalVolume?: number;
  marksAndNos?: string;
  cargoDesc?: string;
  amendFee?: number;
  releasedTo?: string;
}

/** `BlDtos.CargoRequest` 镜像。 */
export interface CreateBlCargoPayload {
  marks?: string;
  cargoDesc?: string;
  pkgs?: number;
  pkgType?: string;
  weightKg?: number;
  volumeCbm?: number;
  hsCode?: string;
  cargoValue?: number;
  currencyCode?: string;
}

/** `BlDtos.CreateRequest` 镜像（bookingId 走路径参数）。 */
export interface CreateBlPayload {
  blType?: string;
  shipperId?: number;
  consigneeId?: number;
  notifyPartyId?: number;
  releaseType?: string;
  freightTerm?: string;
  originalCopies?: number;
  marksAndNos?: string;
  cargoDesc?: string;
  totalPkgs?: number;
  totalWeight?: number;
  totalVolume?: number;
  cargo?: CreateBlCargoPayload[];
}

/* ============================ 补料 SI ============================ */

/** `SiDtos.View` 镜像（含 4.59 追加的 9 字段）。 */
export interface SiView {
  id: number;
  siNo: string;
  bookingId?: number;
  siStatus: string;
  vgmCertNo?: string;
  rejectReason?: string;
  isDangerous?: boolean;
  vgmWeightKg?: number;
  vgmMethod?: string;
  amsNo?: string;
  ensNo?: string;
  afrNo?: string;
  isrNo?: string;
  submitAt?: string;
  confirmAt?: string;
  siCompletedAt?: string;
}

/** `SiDtos.CreateRequest` 镜像（bookingId 走路径参数）。 */
export interface CreateSiPayload {
  vgmWeightKg?: number;
  vgmMethod?: string;
  vgmCertNo?: string;
  amsNo?: string;
  ensNo?: string;
  afrNo?: string;
  isrNo?: string;
  isDangerous?: boolean;
}

/* ============================ 集装箱 ============================ */

/** `ContainerDtos.View` 镜像（含 4.59 追加的 9 字段）。 */
export interface ContainerView {
  id: number;
  containerNo: string;
  bookingId?: number;
  blId?: number;
  currentStatus: string;
  sealNo?: string;
  containerTypeCode?: string;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  etd?: string;
  eta?: string;
  gateInAt?: string;
  loadedAt?: string;
  dischargedAt?: string;
}

/** `ContainerDtos.CreateRequest` 镜像（bookingId 走路径参数）。 */
export interface CreateContainerPayload {
  containerNo: string;
  blId?: number;
  containerTypeCode?: string;
  sealNo?: string;
  carrierId?: number;
  vesselName?: string;
  voyageNo?: string;
  etd?: string;
  eta?: string;
}

/* ============================ 枚举/状态标签 ============================ */

/** BL 状态（与 V48 BL 状态机逐字一致）。 */
export const BL_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  PENDING_CONFIRM: { text: '待客户确认', color: 'processing' },
  CONFIRMED: { text: '已确认', color: 'cyan' },
  AMENDED: { text: '已改单', color: 'gold' },
  ISSUED: { text: '已签发', color: 'blue' },
  RELEASED: { text: '已放单', color: 'green' },
  TELEX_RELEASE: { text: '已电放', color: 'green' },
  VOIDED: { text: '已作废', color: 'red' },
};

/** SI 状态（与 V48 SI 状态机逐字一致）。 */
export const SI_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  DRAFT: { text: '草稿', color: 'default' },
  SUBMITTED: { text: '已提交', color: 'processing' },
  CONFIRMED: { text: '已确认', color: 'cyan' },
  REJECTED: { text: '已驳回', color: 'red' },
  COMPLETED: { text: '已归档', color: 'green' },
};

/** 集装箱状态（与 V48 CONTAINER 状态机逐字一致）。 */
export const CONTAINER_STATUS_LABEL: Record<string, { text: string; color: string }> = {
  PRE_PICKUP: { text: '待提空柜', color: 'default' },
  PICKED: { text: '已提空柜', color: 'processing' },
  STUFFED: { text: '已装箱', color: 'processing' },
  GATED_IN: { text: '已进港', color: 'blue' },
  LOADED: { text: '已装船', color: 'blue' },
  IN_TRANSIT: { text: '在途', color: 'cyan' },
  DISCHARGED: { text: '已卸船', color: 'cyan' },
  DELIVERED_OUT: { text: '已提货出港', color: 'geekblue' },
  DISPATCHED: { text: '已派送', color: 'geekblue' },
  SIGNED: { text: '已签收', color: 'green' },
  EXCEPTION: { text: '异常', color: 'red' },
};

/** 集装箱当前状态 → 下一节点动作（`ContainerServiceImpl.stepOf` 的 action 名与中文文案）。 */
export const CONTAINER_NEXT_ACTION: Record<string, { action: string; label: string }> = {
  PRE_PICKUP: { action: 'pick', label: '提取空柜' },
  PICKED: { action: 'stuff', label: '装箱完成' },
  STUFFED: { action: 'gate_in', label: '进港' },
  GATED_IN: { action: 'load', label: '装船' },
  LOADED: { action: 'depart', label: '开船' },
  IN_TRANSIT: { action: 'discharge', label: '卸船' },
  DISCHARGED: { action: 'deliver_out', label: '提货出港' },
  DELIVERED_OUT: { action: 'dispatch', label: '派送' },
  DISPATCHED: { action: 'sign', label: '签收' },
};

/* ============================ service ============================ */

export const blService = {
  /** GET /bookings/{bookingId}/bls — 按订舱列提单（id 倒序）。 */
  listByBooking: (bookingId: number) =>
    request.get(`/bookings/${bookingId}/bls`) as unknown as Promise<BlView[]>,

  /** GET /bl/{id}。 */
  get: (id: number) => request.get(`/bl/${id}`) as unknown as Promise<BlView>,

  /** POST /bookings/{bookingId}/bl — 创建提单草稿。 */
  create: (bookingId: number, payload: CreateBlPayload) =>
    request.post(`/bookings/${bookingId}/bl`, payload) as unknown as Promise<BlView>,

  /** POST /bl/{id}/submit — DRAFT → PENDING_CONFIRM（需该订舱存在 CONFIRMED 的 SI）。 */
  submit: (id: number) => request.post(`/bl/${id}/submit`) as unknown as Promise<BlView>,

  /** POST /bl/{id}/confirm — PENDING_CONFIRM → CONFIRMED。 */
  confirm: (id: number) => request.post(`/bl/${id}/confirm`) as unknown as Promise<BlView>,

  /** POST /bl/{id}/return — PENDING_CONFIRM → DRAFT（驳回原因）。 */
  returnDraft: (id: number, reason: string) =>
    request.post(`/bl/${id}/return`, { reason }) as unknown as Promise<BlView>,

  /** POST /bl/{id}/amend — CONFIRMED → AMENDED（原因 + 改单费）。 */
  amend: (id: number, reason: string, fee?: number) =>
    request.post(`/bl/${id}/amend`, {
      reason,
      ...(fee !== undefined ? { fee } : {}),
    }) as unknown as Promise<BlView>,

  /** POST /bl/{id}/issue — CONFIRMED → ISSUED（签发日期 YYYY-MM-DD）。 */
  issue: (id: number, issueDate: string) =>
    request.post(`/bl/${id}/issue`, { issueDate }) as unknown as Promise<BlView>,

  /** POST /bl/{id}/release — ISSUED → RELEASED（交付对象）。 */
  release: (id: number, releasedTo: string) =>
    request.post(`/bl/${id}/release`, { releasedTo }) as unknown as Promise<BlView>,

  /** POST /bl/{id}/telex-release — ISSUED → TELEX_RELEASE（授权人 ID 可空）。 */
  telexRelease: (id: number, authorizedBy?: number) =>
    request.post(
      `/bl/${id}/telex-release`,
      authorizedBy !== undefined ? { authorizedBy } : {},
    ) as unknown as Promise<BlView>,

  /** POST /bl/{id}/void — 任意可作废状态 → VOIDED（作废原因）。 */
  voidBl: (id: number, reason: string) =>
    request.post(`/bl/${id}/void`, { reason }) as unknown as Promise<BlView>,
};

export const siService = {
  /** GET /bookings/{bookingId}/sis — 按订舱列补料（id 倒序）。 */
  listByBooking: (bookingId: number) =>
    request.get(`/bookings/${bookingId}/sis`) as unknown as Promise<SiView[]>,

  /** GET /si/{id}。 */
  get: (id: number) => request.get(`/si/${id}`) as unknown as Promise<SiView>,

  /** POST /bookings/{bookingId}/si — 创建补料草稿。 */
  create: (bookingId: number, payload: CreateSiPayload) =>
    request.post(`/bookings/${bookingId}/si`, payload) as unknown as Promise<SiView>,

  /** POST /si/{id}/submit — DRAFT → SUBMITTED（vgmMethod 必填）。 */
  submit: (id: number) => request.post(`/si/${id}/submit`) as unknown as Promise<SiView>,

  /** POST /si/{id}/confirm — SUBMITTED → CONFIRMED（vgmCertNo 非空且 vgmWeightKg > 0）。 */
  confirm: (id: number) => request.post(`/si/${id}/confirm`) as unknown as Promise<SiView>,

  /** POST /si/{id}/reject — SUBMITTED → REJECTED（驳回原因）。 */
  reject: (id: number, reason: string) =>
    request.post(`/si/${id}/reject`, { reason }) as unknown as Promise<SiView>,

  /** POST /si/{id}/complete — CONFIRMED → COMPLETED。 */
  complete: (id: number) => request.post(`/si/${id}/complete`) as unknown as Promise<SiView>,
};

export const containerService = {
  /** GET /bookings/{bookingId}/containers — 按订舱列集装箱（id 倒序）。 */
  listByBooking: (bookingId: number) =>
    request.get(`/bookings/${bookingId}/containers`) as unknown as Promise<ContainerView[]>,

  /** GET /containers/{id}。 */
  get: (id: number) => request.get(`/containers/${id}`) as unknown as Promise<ContainerView>,

  /** POST /bookings/{bookingId}/containers — 登记集装箱（containerNo 必填）。 */
  create: (bookingId: number, payload: CreateContainerPayload) =>
    request.post(`/bookings/${bookingId}/containers`, payload) as unknown as Promise<ContainerView>,

  /** POST /containers/{id}/transition — 推进节点（action 见 CONTAINER_NEXT_ACTION / exception）。 */
  transition: (id: number, action: string, reason?: string) =>
    request.post(`/containers/${id}/transition`, {
      action,
      ...(reason ? { reason } : {}),
    }) as unknown as Promise<ContainerView>,
};

export default { blService, siService, containerService };
