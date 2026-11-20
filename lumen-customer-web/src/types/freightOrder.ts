/**
 * 4.6 — 货运委托单 TypeScript 类型。
 *
 * 对应后端:
 *   lumen-parent/lumen-order/src/main/java/com/lumen/order/dto/OrderView.java
 *   lumen-parent/lumen-order/src/main/java/com/lumen/order/dto/OrderDetailView.java
 *   lumen-parent/lumen-customer/src/main/java/com/lumen/customer/dto/PortalFreightOrderRequest.java
 *
 * 字段名用 camelCase, 与 Jackson 默认命名策略一致。
 */

/**
 * 货物明细行 —— 对应后端 `CargoView` 的 **22 个字段**。
 *
 * <p>⚠️ **响应侧与请求侧的布尔字段类型不一样**: `CargoView.isStackable` /
 * `isDangerous` 是 `Integer` (0/1), 而请求侧的 `CargoRequest.isStackable` /
 * `isDangerous` 是 `Boolean`。本接口按**响应侧** (`CargoView`) 声明 —— 门户侧
 * 详情页读回来的就是 Integer; 下单请求用的是 `Partial<FreightOrderCargoInput>`
 * (4.7 起拆出来的, 布尔字段本来就是 boolean)。
 *
 * <p><b>门户下单表单暴露的货物项</b> —— 共 **8** 项: 品名 / 件数 / 重量 / 体积 /
 * HS 编码, 加上 **危险品申报**三件套 (`isDangerous` / `unNo` / `dangerClass`)。
 * 危险品那三项是 4.7 的 Task 7 加的 —— **在它落地之前**表单只暴露前 5 项,
 * 客户**报不出**危险品, 只能提工单; 客服**能**代勾「危险品 = 是」
 * (admin-web `Order/Form.tsx` 有 `isDangerous` 的下拉), 但 **UN 编号与危险品
 * 类别任何界面都填不了** (admin 端根本没有对应的输入项) —— 这正是门户端
 * 要把这三项一起开放的由来。
 *
 * <p>`isStackable` / `model` / 尺寸三列 (`lengthCm` / `widthCm` / `heightCm`)
 * **至今仍未开放** (门户表单不暴露 → 编辑时靠整行回传保住原值)。
 *
 * <p>⚠️ 别写「与后端逐个对应」这种话 —— 只有真的 22 个字段全齐了才能这么说。
 */
export interface FreightOrderCargo {
  id: number;
  cargoNameCn?: string | null;
  cargoNameEn?: string | null;
  hsCode?: string | null;
  pkgType?: string | null;
  pkgQty?: number | null;
  unit?: string | null;
  weightKg?: number | null;
  netWeightKg?: number | null;
  volumeCbm?: number | null;
  lengthCm?: number | null;
  widthCm?: number | null;
  heightCm?: number | null;
  /** 响应侧 (`CargoView`) 是 Integer (0/1); 请求侧 (`CargoRequest`) 是 Boolean。 */
  isStackable?: number | null;
  cargoValue?: number | null;
  currencyCode?: string | null;
  brandName?: string | null;
  model?: string | null;
  isDangerous?: number | null;
  unNo?: string | null;
  dangerClass?: string | null;
  remark?: string | null;
}

/**
 * 货物明细**请求**行 —— 对应后端 `CargoRequest` 的 21 个字段
 * (响应侧 `CargoView` 是 22 个 —— 多的那个是 `id`)。
 *
 * <p>4.7 拆出来的: 之前请求侧复用 `FreightOrderCargo` (`Partial<>`), 于是
 * `isStackable` / `isDangerous` 的类型是 `number | null`, 而后端 `CargoRequest`
 * 是 `Boolean` —— TS 类型与后端契约不一致 (当时没有实际影响, 因为门户表单
 * 不暴露这两个字段; 4.7 的 Task 7 开放危险品之后, 不一致就会变成真 bug)。
 */
export interface FreightOrderCargoInput {
  cargoNameCn?: string | null;
  cargoNameEn?: string | null;
  hsCode?: string | null;
  pkgType?: string | null;
  pkgQty?: number | null;
  unit?: string | null;
  weightKg?: number | null;
  netWeightKg?: number | null;
  volumeCbm?: number | null;
  lengthCm?: number | null;
  widthCm?: number | null;
  heightCm?: number | null;
  /** 请求侧是 Boolean —— 与后端 `CargoRequest` 一致。 */
  isStackable?: boolean | null;
  cargoValue?: number | null;
  currencyCode?: string | null;
  brandName?: string | null;
  model?: string | null;
  /** 危险品申报 —— 请求侧是 Boolean。 */
  isDangerous?: boolean | null;
  /**
   * UN 编号 —— **勾了危险品时必填** (前端表单规则, 见
   * `FreightOrderForm.tsx` 里 `unNo` 那个 validator)。
   *
   * <p>列本身是 VARCHAR(16); 后端 `CargoRequest.unNo` 只有 `@Size(max = 16)` ——
   * **不强制必填, 也不校验格式** (门户端 `@Valid` 链上会校验长度:
   * `PortalFreightOrderRequest.cargo` 上有 `@Valid`, 级联到 `CargoRequest`)。
   */
  unNo?: string | null;
  /** 危险品类别 —— 危险品时**选填** (VARCHAR(16); 后端 `CargoRequest.dangerClass` 只有 `@Size`, 不强制)。 */
  dangerClass?: string | null;
  remark?: string | null;
}

/**
 * 服务项行 —— 门户侧**读出**不会有 supplierId / costAmount (后端读出侧
 * `withoutInternalCost()` 已抹掉; 写入侧 `stripInternalCost` 也强制置 null)。
 *
 * <p>⚠️ 响应侧 (`ServiceItemView.isMandatory` 是 `Integer` 0/1) 与请求侧
 * (`ServiceItemRequest.isMandatory` 是 `Boolean`) 类型不同 —— 请求侧用
 * `FreightOrderServiceItemInput`。
 *
 * <p>`source` 后端写入时硬编码成 `MANUAL`, 请求侧没有这个字段 (后端
 * `ServiceItemRequest` 共 12 个字段, 不含 `source`) → 整行回传时**要显式丢掉**。
 */
export interface FreightOrderServiceItem {
  id: number;
  feeType?: string | null;
  feeName?: string | null;
  feeCategory?: string | null;
  calcBasis?: string | null;
  qty?: number | null;
  unitPrice?: number | null;
  amount?: number | null;
  currencyCode?: string | null;
  isMandatory?: number | null;
  /**
   * 服务项来源 —— 后端写入时硬编码成 `OrderConstants.SRC_MANUAL` (`MANUAL`),
   * 请求侧**没有**这个字段 (后端 `ServiceItemRequest` 不含 `source`),
   * 所以整行回传时**要显式丢掉**。
   */
  source?: string | null;
  remark?: string | null;
}

/**
 * 服务项**请求**行 —— 对应后端 `ServiceItemRequest` 那 12 个字段里的 **10 个**
 * (响应侧 `ServiceItemView` 是 14 个 —— 多的是 `id` 与 `source`;
 *  门户读出侧还会被抹掉 `supplierId` / `costAmount`)。
 *
 * <p><b>为什么只有 10 个** —— 后端 `ServiceItemRequest` 那 12 个里的
 * `supplierId` (我方供应商) / `costAmount` (我方成本额) 是**内部成本字段**:
 * 读出侧被 `withoutInternalCost()` 抹成 null, 写入侧又被 `stripInternalCost`
 * 强制置 null —— 客户**没有任何途径**把它们送回来, 所以前端类型里干脆没有。
 *
 * <p>同型问题: 响应侧 `ServiceItemView.isMandatory` 是 `Integer` (0/1),
 * 请求侧 `ServiceItemRequest.isMandatory` 是 `Boolean`。
 */
export interface FreightOrderServiceItemInput {
  feeType?: string | null;
  feeName?: string | null;
  feeCategory?: string | null;
  calcBasis?: string | null;
  qty?: number | null;
  unitPrice?: number | null;
  amount?: number | null;
  currencyCode?: string | null;
  /** 请求侧是 Boolean —— 与后端 `ServiceItemRequest` 一致。 */
  isMandatory?: boolean | null;
  remark?: string | null;
}

/** 列表行。 */
export interface FreightOrderRow {
  id: number;
  orderNo: string;
  customerId: number;
  businessType?: string | null;
  tradeDirection?: string | null;
  incoterms?: string | null;
  serviceType?: string | null;
  originAddress?: string | null;
  destAddress?: string | null;
  totalQty?: number | null;
  totalWeightKg?: number | null;
  totalVolumeCbm?: number | null;
  orderStatus: string;
  settlementCurrency?: string | null;
  etd?: string | null;
  eta?: string | null;
  createdAt?: string | null;
}

/**
 * 详情 —— 对应后端 `OrderDetailView` (41 个组件的 record)。
 *
 * 下面这些字段与后端 record **逐个对应** (名字与类型), 别再少写:
 * `isDangerous` / `closeReason` / `voidReason` / `settledAt` / `closedAt` /
 * `createdBy` / `updatedBy` / `createdChannel`。
 */
export interface FreightOrderDetail extends FreightOrderRow {
  cargoReadyDate?: string | null;
  containerQty?: number | null;
  containerTypeCode?: string | null;
  marksAndNos?: string | null;
  cargoDescription?: string | null;
  isDangerous?: number | null;
  isOversized?: number | null;
  temperatureRange?: string | null;
  remark?: string | null;
  cancelReason?: string | null;
  closeReason?: string | null;
  voidReason?: string | null;
  submittedAt?: string | null;
  confirmedAt?: string | null;
  deliveredAt?: string | null;
  settledAt?: string | null;
  closedAt?: string | null;
  createdBy?: number | null;
  updatedBy?: number | null;
  cargo: FreightOrderCargo[];
  serviceItems: FreightOrderServiceItem[];
  allowedNextStates: string[];
  /**
   * 4.7 / 4.8 — 当前状态是否可编辑 (后端算好: 门户端是「DRAFT **且门户自建**」
   * 为 true; 管理端口径是 DRAFT / PENDING_CONFIRM 两态, **不受建单来源限制**)。
   *
   * <p>声明成可选 (`?`) 是为了容忍**还没升到 4.7 的后端** —— 字段缺省时按
   * 「不可编辑」处理 (前端一律用 `detail.editable === true` 判, 缺省就是 false)。
   */
  editable?: boolean;
  /**
   * 4.8 — 建单来源: `ADMIN`(我方代建) / `PORTAL`(门户自助建单)。
   *
   * <p>取值与后端 `OrderConstants.CHANNEL_ADMIN` / `OrderConstants.CHANNEL_PORTAL` 一致
   * (前端没有 constants 模块, 用字面量 —— 改这里要同步改后端常量)。
   *
   * <p>声明成可选 (`?`) 是为了容忍**还没升到 4.8 的后端** —— 字段缺省时按
   * 「不是我方代建」处理 (不显示提示)。前端**不拿来源去判能不能编辑** ——
   * 「能不能编辑」由后端下发的 `editable` 说了算, 这个字段只用来区分
   * 「不可编辑」的**原因**。
   */
  createdChannel?: string;
}

/** 列表响应 —— 后端 `PageResult<T>`。 */
export interface FreightOrderPageData {
  records: FreightOrderRow[];
  total: number;
  pageNum: number;
  pageSize: number;
}

/** 列表查询参数。 */
export interface FreightOrderListQuery {
  current?: number;
  size?: number;
  status?: string;
  /** 4.7 — 按单号模糊检索 (后端 `orderNo` 走 `LIKE`)。 */
  orderNo?: string;
}

/**
 * 下单请求 —— 对应后端 `PortalFreightOrderRequest` (19 个组件)。
 *
 * **没有 customerId** —— 客户归属由后端从 JWT 强制注入, 客户端不能指定。
 */
export interface FreightOrderCreateRequest {
  businessType: string;
  tradeDirection: string;
  incoterms: string;
  serviceType: string;
  originAddress?: string | null;
  destAddress?: string | null;
  cargoReadyDate?: string | null;
  etd?: string | null;
  eta?: string | null;
  containerQty?: number | null;
  containerTypeCode?: string | null;
  marksAndNos?: string | null;
  cargoDescription?: string | null;
  isOversized?: boolean | null;
  temperatureRange?: string | null;
  settlementCurrency?: string | null;
  remark?: string | null;
  cargo: Array<Partial<FreightOrderCargoInput>>;
  serviceItems: Array<Partial<FreightOrderServiceItemInput>>;
}

/**
 * 编辑请求 —— 4.7 起与建单请求**同构** (门户端本来就没有 customerId)。
 *
 * <p>后端 `PUT /api/customer/freight-order/{id}` 收的也是
 * `PortalFreightOrderRequest` —— 建单与编辑**同一个 DTO**, 字段逐个一致。
 */
export type FreightOrderUpdateRequest = FreightOrderCreateRequest;
