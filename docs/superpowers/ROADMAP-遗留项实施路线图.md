# Lumen 遗留项实施路线图

日期：2026-12-17（4.29 完成后整理）
依据：`docs/superpowers/PM-进度分析与后续安排-2026-12-01.md` §25 及各迭代 spec/plan
状态：截至 `7babb43`（4.29 委托单导出已推送）

> 本文件把 PM 各节累积的「仍未做」整理成**可执行的迭代切片**。每条已核实后端现状，
> 区分「纯前端 / 需补后端端点 / 需数据模型改动」，避免排期时才发现缺口。
> 每条按 superpowers 纪律执行：spec → plan → RED→GREEN → 全量 → 推送。

## 0. 全局坐标

- 导出范式（4.28 报关 → 4.29 委托单）已验证：`ExportSupport`（xlsx/pdf/CJK）+
  域 ExportService + `GET /{domain}/export` + 前端两按钮（当前筛选、blob 下载）。
- 后端通用能力：`ExportSupport` 在 `lumen-common`，xlsx=POI SXSSF、pdf=itextpdf 5+
  STSong-Light 中文字体。新域导出**零改动复用**，只需域侧映射 + 端点 + 前端按钮。
- 测试基线（本机）：后端全量 ~17 分钟、admin-web 全量 ~15 分钟、客户门户 ~9 分钟；
  **并行超时假红是常态**，失败判定必须比对历史全量日志 + 单文件隔离，不能只看单文件。
- 复用库跑全量前先备份+重建 `lumen` 库、启动 Redis，跑完 shutdown nosave。

## 1. 批次 A — 导出范式铺开（低风险，纯复用，可连续做）

**共同前置**：无（ExportSupport 已就绪）。每域一套：域 ExportService + controller
`GET /{res}/export` + 前端 service/按钮。**全部零迁移、零 RBAC**（复用各域 `*:view`）。

已核实各域后端全量查询能力（决定改造量）：

| 迭代 | 域 | 可复用的 list | 前端目标页 | 改造量 |
| --- | --- | --- | --- | --- |
| 4.30 | 报价 | `InquiryService.list(status,customerId)` / `QuotationService.list(status,customerId)` | `Quotation/Inquiry/List`、`Quotation/Quotation/List` | 纯复用，2 端点 |
| 4.31 | 订舱 | `BookingService.list(status,orderId)` | `Booking/List` | 纯复用，1 端点 |
| 4.32 | 段 + 装卸工单 | `SegmentService.list(status,orderId,mode)` / `HandlingOrderService.list(status,taskId)` | `Segment/List`、`Handling/List` | 纯复用，2 端点 |
| 4.33 | 逆向 | `ReturnRequestService.list(status,customerId)` / `ReturnOrderService.list(status,requestId)` | `Reverse/List` | 纯复用，2 端点 |
| 4.34 | 跟踪 | `TrackingIngestService.list(orderId,pipelineStatus)` / `ExceptionService.list(status,severity)` | `Tracking/List`、`Tracking/Exception/List` | 纯复用，2 端点 |

每条验收口径：新增导出服务 + controller 用例 RED→GREEN；前端 service/按钮用例 RED→GREEN；
tsc/build；前后端全量失败集合 ⊆ 基线；改动仅对应域模块 + admin-web 对应页。

> 说明：报价/订舱/段/逆向的 list 参数与各自列表页筛选可能不完全同名（如 tracking 用
> `pipelineStatus`、exception 用 `severity`），实现时以「导出筛选 = 列表筛选」为准逐页核对。

## 2. 批次 B — 导出增强（中风险，需设计）

> **状态：暂停（2026-12-20 用户明确「不做导出任务，先开发业务」）。** 4.35–4.37 全部暂缓，
> 不排期、不启动；后续若要恢复，由用户另行明示。已完成的批次 A（4.30–4.34 导出端点铺开）
> 不受影响，保持现状。

### 4.35 — 勾选行批量导出
- 现状：全部列表无 `rowSelection`；后端导出端点按筛选条件整表导出，无「按 ID 集合」入口。
- 范围：前端给表格加勾选；后端导出端点加 `ids` 参数（逗号分隔或 JSON 数组），
  ExportService 优先按 ids 过滤、否则按筛选。
- 需决断：`ids` 上限（防超大请求）、跨页勾选如何持有、与「当前筛选」的优先级。
- 前置：批次 A 至少完成 1-2 域（拿到可改造的导出端点范式）。
- 验收：勾选 2 行→导出恰好 2 行；不勾选→按筛选整表；ids 越界/非法有错误码。

### 4.36 — 客户门户导出
- 现状：客户侧只有 `InvoiceList`/`ReconList` 接了 xlsx 导出（4.5C-2）；
  客户三域只读页（段/任务/退货）无导出端点。
- 范围：`Customer*Controller` 加导出端点（客户归属用 `PortalIdentity`+JWT，**不能从参数传 customerId**），
  customer-web 加按钮。
- 风险：客户侧导出是数据出境敏感面，需确认产品上是否允许商家导出段/任务明细。
- 验收：导出仅含当前登录客户的行（归属测试必须覆盖「A 客户查 B 客户 orderId → 空/拒绝」）。

### 4.37 — PDF 文本级校验 + 复杂排版
- 现状：4.28/4.29 的 PDF 只验证「%PDF 开头 + 字节 > 阈值 + 中文不抛异常」。
- 范围：用 pdfbox（本地仓 3.0.x）在测试里抽取文本，断言中文表头/数据正确；
  可选加页眉/页码/签名栏。
- 前置：无；可独立做，适合作为纯测试增强片。
- 验收：PDF 文本抽取断言通过（这是当前 ExportSupport 的可提升项）。

## 3. 批次 C — 深链与详情（中风险，部分需补后端）

### 4.38 — 管理端订单详情深链到段/任务
- 现状：admin `Order/Detail.tsx` 无段/任务入口；客户侧同类深链 4.26 已做（`?orderId=`）。
- 范围：详情页头部加两按钮 → `/segment/segments?orderId=` 与 `/handling/tasks?orderId=`。
- **关键缺口**：admin 段/任务列表是 ProTable 搜索表单，**不支持 URL 预填 `orderId`**
  （客户侧 4.25 已支持）。需先给这两个 ProTable 加 `useSearchParams` 预填。
- 验收：从订单详情点入，段/任务列表自动按 orderId 过滤。

### 4.39 — 城配单 → 段/任务深链（已完成，按实测改为显式关联）
- **已完成（2026-12-18，§28）**：实测 `WmsDeliveryLine/Stop.orderId` 指向配送单自身、
  `wms_delivery_order` 无委托单关联列 → 改为 V55 加 `freight_order_id` 显式关联 +
  `GET/PUT /dispatch/orders/{id}/order-ref` + 管理端关联/深链 + 客户侧按关联显示深链。
- 原验收：有映射的单可跳转；无映射的单不臆造；归属/权限正确（IT + 前后端测试已覆盖）。

### 4.40 — 客户侧段/工单/质检详情（已完成，2026-12-18，§29）
- **已完成**：按 `BlService.getOwned` 范式补 3 类只读端点 —— `GET /api/customer/segments/{segmentId}`、
  `GET /api/customer/handling/tasks/{taskId}`、`GET /api/customer/reverse/orders/{id}/inspections`；
  零迁移零新权限；客户侧加段/任务详情页与列表「详情」入口、退货详情内嵌质检记录表。
- 实测订正：`get`/`inspections` 与 View 本已存在，只缺按 JWT 归属取单条；质检是记录集合不是单条详情。
- 原验收：列表行可点进详情；越权访问返回 404/403 且不泄露存在性（IT + 契约测试 + 页面测试已覆盖）。

## 4. 批次 D — 数据与能力缺口（高风险，需数据模型/事件改动）

### 4.41 — 报关 redraft + inspect_exception 后端补口（已完成，2026-12-18，§30）
- **已完成**：V50 实测已 seed 两条转移，事件/权限也已就绪 → 零迁移、零新权限、零 RBAC 快照、
  零新事件类型；仅补 `POST /{id}/redraft`（`customs:create`）与 `POST /{id}/inspect-exception`
  （`customs:inspect`，均带 `@Audit`）+ 服务方法 + 管理端「重新编辑」「查验异常」按钮。
- 实测订正：`returnToDraft` 本已能 RETURNED→DRAFT，但 `/return` 语义是退回；本片把「重新编辑」
  显式成独立端点，不改既有行为。`INSPECTION_EXCEPTION` 在 V50 无出边，仍为终态。
- 原验收：转移用例 + 权限 + 全量 RBAC 快照通过（新增 `CustomsSchemaIT` 断言锁两条 seed，
  全量 RBAC 快照未改动且通过）。

### 4.42 — 枢纽/资源 CRUD 与全量资源列表（已完成，2026-12-18，§31）
- **已完成**：V56 seed 2 个维护权限（290/291）与 4 条角色绑定；`OrderSchemaIT` 快照串补
  `1-290,1-291,17-290,17-291` 且上界 289→291；`HandlingSchemaIT` 加 V56 断言。
  后端 `GET /resources`（全量含占用中）+ hub/resource 的 create/update/delete 共 9 个端点
  （写操作带 `@Audit`），服务层加前置校验与引用/占用检查；前端资源台改全量列表 + 状态筛选
  + 枢纽/资源 CRUD 表单，按新权限码守卫。
- 实测订正：路线图的「高风险、需新权限码、需重算快照」判断**成立**，本片正面处理；
  编号不引入 `NumberGenerator`/`sys_number_rule`（沿用 V52 人工可读编号，由表单填写）；
  资源 `resStatus`/`occupiedBy` 不进 update 入参，仍由 occupy/release 的 CAS 维护。
- 原验收：CRUD 全链路（新增 `HandlingCrudIT`）+ RBAC 快照更新 + 资源台显示占用中资源，
  均通过；详见 `2026-12-18-iteration-4.42-verification.md`。

### 4.43 — 供应商应付域与 WMS 采购入库真实接线（已完成，2026-12-18，§32）
- 现状：PM 多节标注「供应商应付域需先建 `t_payable`」「真实 WMS 采购入库/财务应付接线」。
- 范围：需数据模型设计（新表 + 迁移）+ 事件订阅 + 端到端 outbox IT。
- 风险：最大——涉及新表、新事件、新权限、跨模块编排。
- **已完成**：V57 建 `t_payable` + `AP` 编号规则（id=18）+ `SUPPLIER_PAYABLE` 状态机 4 条 +
  权限 292/293 与绑定 609..614；V58 加 `wms_inbound_note.source_po_id` 与
  `uk_wms_inbound_source_po`。`lumen-finance` 新增应付域（事件 `ap.created/approved/paid/cancelled`、
  服务按 poId 幂等 + 编号 + 状态机 + 同事务事件、控制器 list/get/approve/pay/cancel 带 `@Audit`）；
  `lumen-bootstrap` 两个 `@Primary` 适配器把 `PayablePort`/`InventoryReceiptPort` 接到真实应付与
  WMS DRAFT 入库单（不订阅 `po.received`，避免双写）；`OrderSchemaIT` 快照上界 291→293。
- 实测订正：路线图「事件订阅」改为端口 `@Primary` 适配器（端口本已在收货事务中同步调用）；
  WMS 适配器仅建 DRAFT 单不写库存账，`customerId=0`、仓库取租户首个 ACTIVE、跳过
  UNQUALIFIED/无 SKU/非正数量行。
- 验收：`PayableServiceTest`(11)+`PayableControllerTest`(5)+3 IT 类 17 条全绿；空库全量
  269 类/1602 条 0 失败（bootstrap 323）；admin-web 无改动全量 501 条中 9 条超时假红经逐文件
  隔离 35/35 全绿；详见 `2026-12-18-iteration-4.43-verification.md`。

## 5. 批次 E — 工程治理（可穿插，不占业务排期）

### 4.44 — 前后端并行超时假红治理（已完成，2026-12-19，§33）
- 现状：`FinanceInvoiceList` 2 条、`FinanceRuleList` 1 条、`Order/Detail` 1 条长期假红；
  全量偶发 12 条超时，单文件隔离全过。
- 范围：给这些重用例单独放宽 vitest timeout（如 30s/60s），或降低全量并发度；
  目标是全量一次跑绿，消除「比对历史日志判假红」的人工成本。
- 前置：无，可任意时间穿插。
- 验收：连续 2 次全量无超时假红。
- **已完成**：vitest.config.ts 加 `testTimeout 120000` / `hookTimeout 60000` / `maxWorkers 2` /
  `minWorkers 1`，setupTests.ts 加 `asyncUtilTimeout 15000`，6 个重用例文件显式超时统一 180000，
  新增配置契约测试钉住这些值。实测 `npm test`（无 CLI 覆盖）连续 2 次 104 文件 / 504 条 0 失败，
  后端全量并行 269 类 / 1602 条 0 失败；详见 `2026-12-19-iteration-4.44-verification.md`。

### 4.45 — 管理端供应商应付页面（已完成，2026-12-19，§34）
- 用户「导出的功能先暂停，先做其它业务」，选定本片（4.43 spec 原标不做，后端已就绪）。
- 范围：纯前端接线 —— `financePayableService`（5 端点）+ `SupplierPayableList`（ProTable +
  状态/供应商筛选 + 按状态的操作按钮 + 取消原因弹窗）+ 页面 wrapper + `/finance/payables` 路由 +
  菜单（perm `finance:payable:view`）+ 中英 i18n。零后端改动、零迁移、零 RBAC。
- 验收：T1 RED 2 文件 → GREEN 11 条全绿；tsc 0 错误、build 成功；admin-web 全量
  106 文件 / 515 条 0 失败（4.44 基线 104/504 + 2 文件/11 条）；后端全量并行 269 类 / 1602 条 0 失败。
  详见 `2026-12-19-iteration-4.45-verification.md`。

### 4.46 — 应付冲销与红冲（PAID 逆向）（已完成，2026-12-19，§35）
- 用户「财务冲销和红冲也一起做」。4.43 应付单 PAID 是终态、无逆向出口，本片补上。
- 后端：V59 `t_payable_reversal` + PRV 编号 + `PAID→REVERSED@reverse` + 权限 294/295 +
  绑定 615..618；`PayableEvent` 加 ap.reversed/ap.red_flushed；`PayableReversalService(Impl)` 整单冲销
  （幂等优先，金额=原单−已红冲，原单→REVERSED）与部分红冲（可多次，累计≤原单，状态不变）；
  `PayableController` 加 3 端点。
- 前端：service 加 reverse/redFlush/listReversals；应付列表 PAID 行按新权限显示冲销/红冲按钮与弹窗。
- 验收：T1 单测 15 条 + 4 IT 类 22 条全绿；T2 前端 2 文件全绿、tsc 0、build 成功；
  后端全量 272 类 / 1619 条 0 失败（bootstrap 330）；admin-web 全量 106 文件 / 520 条 0 失败；
  详见 `2026-12-19-iteration-4.46-verification.md`。

### 4.47 — 需求预测建议订阅（已完成，2026-12-19，§36）
- 用户「需求预测订阅也接着做」。仓库只有文档 22、无 forecast 代码模块/表/事件源，
  故不建完整预测模块，只落地「预测建议 → 采购申请」联动链路。
- 后端：第 12 个采购事件键 `pu.demandSuggested` + `DemandSuggested` 子类（独立构造器携带明细）；
  `DemandSuggestionService.suggest` 校验 + 确定性 requestId + 事务内发事件；
  `DemandSuggestedListener` 订阅 → 幂等建 DRAFT 采购申请（reqType=MATERIAL）。
  零迁移、零新权限、零 RBAC 快照。
- 验收：T1 单测 4 条 + 6 类 IT 16 条全绿；后端全量 275 类 / 1625 条 0 失败（bootstrap 331）；
  admin-web 全量 106 文件 / 520 条 0 失败；详见 `2026-12-19-iteration-4.47-verification.md`。

### 4.48 — 轻量只读供应商门户（已完成，2026-12-20，§37）
- 用户「导出暂停、继续做其它业务」，从候选中选定「轻量只读门户」。
- 后端：V60 建 `t_supplier_user_link` + supplier 角色(19) + 权限 296/297/298 + 绑定 619..621；
  JWT `aud=supplier` 路由 + `active_supplier_id` claim + SupplierContext 链；认证服务 + 5 只读端点
  （合同/订单/应付，supplierId 从上下文强制取，详情越权 404）。零写操作、零新业务表。
- 前端：新建 lumen-supplier-web 轻量工程（登录/多供应商选择 + 合同/订单/应付三只读列表）。
- 验收：T1 单测 14 条 + IT 16 条全绿；后端空库全量 279 类 / 1645 条 0 失败（bootstrap 337）；
  admin-web 520 条、supplier-web 7 条全绿；customer-web 27 条超时假红（9 文件隔离复验全绿）。
  详见 `2026-12-19-iteration-4.48-verification.md`。

### 4.49 — customer-web 超时假红治理（已完成，2026-12-22，§39）
- 用户「先做 customer-web 超时假红治理」。4.44 只治理了 admin-web，4.48 三前端并行全量中
  customer-web 27 条 5s 超时假红（9 文件隔离复验全绿，非回归）。
- 交付：`vite.config.ts` 加 testTimeout 120000 / hookTimeout 60000 / teardownTimeout 30000 /
  maxWorkers 2 / minWorkers 1；`test-setup.ts` 加 `configure({ asyncUtilTimeout: 15000 })`；
  8 个重用例文件 51 处显式超时 → 180000；新增配置契约测试（3 条）防回退。零业务代码改动。
- 验收：`npm test` 连续 2 次全量均 **33 文件 / 223 条 0 失败**（第一次与后端并行负载复现 4.48 场景）；
  后端全量 279 类 / 1645 条 0 失败（零后端改动）。治理前需人工比对基线 + 9 文件隔离复验，
  治理后直接跑绿。详见 `2026-12-22-iteration-4.49-verification.md`。

### 4.50 — 采购质量扣款与退换索赔（已完成，2026-12-23，§40）
- 用户「下一片先做，你帮我定方向」，从 4.20 遗留 3 项中选定质量扣款/退换，补上
  「质检差异 → 扣款审批 → 应付部分红冲」闭环。
- 后端：V61 建 `t_quality_claim` + QCL 编号 + `QUALITY_CLAIM` 5 态 + 权限 299/300 +
  绑定 622..625；7 端点 + 5 事件键 + 错误码 31021–31025；结算调 4.46 `redFlush`（仅 PAID）。
- 前端：`qualityClaim.ts` + `QualityClaimList.tsx` + `/procurement/quality-claims` 路由/菜单/i18n。
- 验收：T1 单测 14 + IT 5、前端 13 条全绿，tsc 0 / build 成功；后端空库全量
  **283 类 / 1662 条 0 失败**（bootstrap 342）；admin-web 108 / 533、customer-web 33 / 223、
  supplier-web 2 / 7 全 0 失败。详见 `2026-12-23-iteration-4.50-verification.md`。

### 4.51 — 采购合同电子签与版本化（已完成，2026-12-23，§41）
- 用户「继续推进业务」，从 4.20 最后 2 项遗留中选定合同电子签与版本化，补上
  「双签凭据 + 合同变更历史 + 转单守卫」闭环。
- 后端：V62 建 t_contract_version / t_contract_signature + CONTRACT_VERSION 7 态 +
  权限 301/302 + 绑定 626..629；10 端点 + 4 事件键 + 错误码 31026–31030；
  SHA-256 签署摘要防错版，PR→PO 转单仅对版本化合同强制 ACTIVE 且双签（存量零回归）。
- 前端：contractVersionService.ts + ContractVersionList.tsx + /procurement/contract-versions 路由/菜单/i18n。
- 验收：T1 单测 28 + IT 20、前端 13 条全绿，tsc 0 / build 成功；后端空库全量
  **287 类 / 1675 条 0 失败**（bootstrap 347）；admin-web 110 / 546、customer-web 33 / 223、
  supplier-web 2 / 7 全 0 失败。详见 `2026-12-23-iteration-4.51-verification.md`。

### 4.52 — 采购询比价与多轮报价（已完成，2026-12-26，§42）
- 用户「继续开发」；PM 4.20 最后一项遗留收口，补齐「询价 → 多轮报价 → 比价 → 授标 → 转 PO」。
- 后端：V63 建 5 张 RFQ 表 + RFQ 编号 id=21 + RFQ 7 转换 / RFQ_QUOTE 3 转换 +
  权限 303/304 + 绑定 630..633；13 端点 + 8 事件键 + 错误码 31031–31042；
  授标生成 DRAFT 采购订单（po_id 回写、幂等）。
- 前端：rfq.ts + RfqList.tsx + /procurement/rfqs 路由/菜单/i18n。
- 验收：T1 单测 21 + 定向 IT 22、前端 17 条全绿，tsc 0 / build 成功；后端空库全量
  **291 类 / 1701 条 0 失败**（bootstrap 354）；admin-web 112 / 563（1 条既有超时假红，
  隔离复跑 4/4 绿）、customer-web 33 / 223、supplier-web 2 / 7。
  详见 `2026-12-26-iteration-4.52-verification.md`。

## 6. 建议执行顺序与依赖

```
批次 A（4.30→4.34 导出铺开，纯复用、可连续快跑）
   ↓ 拿到成熟的多域导出范式
批次 B（4.35 勾选导出 → 4.36 客户导出 → 4.37 PDF 校验）
   ↓
批次 C（4.38 管理端深链 → 4.39 城配单深链 → 4.40 客户详情）
   ↓
批次 D（4.41 报关补口 → 4.42 枢纽 CRUD → 4.43 应付/WMS，风险递增）
批次 E（4.44 超时治理）可随时穿插
```

**优先级建议**：批次 A 性价比最高（零后端新能力、范式复用、每片独立可交付）；
批次 C 的 4.38 依赖一个小的 ProTable 预填改造，可与 A 穿插；批次 D 风险最高，
建议放到最后并在每片前单独出 design spec 评审。

## 7. 每条迭代的固定执行清单（沿用既有纪律）

1. spec（范围/端点映射/不做项/验收口径）→ plan（T1..Tn，先 RED 后 GREEN）
2. 每片提交：后端域模块 / 前端页面，分开提交
3. 验收：新增用例串行全绿 → tsc/build → 前端全量（限并发）→ 后端全量（干净库）
4. 失败判定：比对历史全量日志 + 单文件隔离，确认 ⊆ 基线才可收尾
5. 记录：回填 plan 执行记录 + PM 新增章节 + 当日工作日志
6. 提交文档 → `git push origin main` → 核验 `HEAD == origin/main`、工作区干净

### 4.53 — 拒签/退关事件驱动退运与段/转运状态联动（已完成，2026-12-27，§43）
- 补 4.19 遗留闭环：派送异常 `REJECTED` 新建事件（`delivery_exception.state_changed`）→ 自动
  幂等建退运申请 `EXECUTING`（`REJECT-DLV:{exceptionId}`、`REJECT`/`DELIVERY_REJECT`、系统审批
  `approverId=0`）+ 逆向单 `PENDING_RECEIVE` + 段取消/异常 + 转运异常；零迁移/零新键/零新权限。
- 后端：`lumen-reverse` 加 `lumen-dispatch`；`RejectShipmentService` 按当前态续跑；
  `ReverseDeliveryRejectListener` 仅处理新建事件并维护 `TenantContext`；bootstrap `@Primary`
  `ReverseRejectionAdapter` 驱动 `SEGMENT`（`PENDING→CANCELLED`、`PICKED/IN_TRANSIT/ARRIVED→EXCEPTION`）
  与 `TS`（`PENDING/ARRIVED/LOADING→EXCEPTION`）；`onReject` 加事务与终态/无委托单守卫。
- 顺带修复：CS SLA 监听器 `severity=null` 致派送异常事件死信 → 按既有口径派生。
- 验收：T1 单测 33、定向 IT 4 全绿；后端空库全量 **295 类 / 1725 条 0 失败**（bootstrap 362）；
  前端零改动。详见 `2026-12-27-iteration-4.53-verification.md`。
- 前端：无改动。

### 4.54 — WMS 库内作业：移库 / 盘点 / 波次拣货（已完成，2026-12-29，§44）
- 新迁移 V64：6 表（`wms_move_order/wms_move_line`、`wms_stock_count/wms_stock_count_line`、
  `wms_pick_wave/wms_pick_task`）+ 编号规则 22–24（`WMS_WAVE:WV`/`WMS_MOVE:MV`/`WMS_COUNT:SC`）
  + 11 状态转换（`WMS_MOVE`/`WMS_PICK_WAVE`/`WMS_STOCK_COUNT`）+ 17 权限（`wms:wave:*`/`wms:move:*`/`wms:count:*`）
  + 57 角色绑定；3 个新 outbox 事件键（`wms.wave.completed`/`wms.move.completed`/`wms.count.adjusted`）。
- 后端 `lumen-wms`：`InventoryMoveService`（DRAFT 维护、执行原子转移发事件、取消）、
  `StockCountService`（按 qty>0 快照/补行/录数/算差异/差异调整发事件/零差异关闭/取消）、
  `PickWaveService`（PICKING 出库单行生成任务、拣货委托 `OutboundService.pickLine`、波次完成发事件、PENDING 取消）
  + 3 控制器 22 端点（`/wms/move-orders`、`/wms/stock-counts`、`/wms/pick-waves`）。
- 前端：WMS 服务 3 个（`wave/move/stockCount`，`asData<T>` 收窄）+ 3 页面（波次/移库/盘点，弹窗/抽屉/按状态动作）
  + 路由/菜单/i18n。
- 验收：后端空库全量 **302 类 / 1778 条** 0 失败（bootstrap 377）；前端 118 文件 / 602 条全绿，tsc 0，build 成功。
  详见 `2026-12-28-iteration-4.54-verification.md`。
- 遗留：盘点不冻结库存、差异调整未接审批阈值、波次未做 SKU 聚合/拣货路径、不支持单任务取消。

### 4.55 — 需求预测：预测批次 / 货量预测 / 偏差校准（已完成，2026-12-29，§45）
- 新迁移 V65：2 表（`t_forecast_run`、`t_forecast_item`）+ 编号规则 25（`FORECAST_RUN:FC-yyyyMMdd-0001`）
  + 4 状态转换（`FORECAST_RUN`：PENDING→RUNNING→COMPLETED/FAILED、COMPLETED→RECALIBRATED）
  + 5 权限（`forecast:run:{list,view,create,execute,recalibrate}`，322–326）+ 16 绑定（691–706）；
  4 个新 outbox 事件键（`forecast.completed`/`forecast.failed`/`forecast.recalibrated`/`demand.alert`）。
- 后端新模块 `lumen-forecast`：SMA + 置信区间计算器（z 表 80/90/95/99、下限截 0、4 位 HALF_UP）、
  维度 GLOBAL / CUSTOMER / ROUTE、粒度 DAY/WEEK/MONTH、`t_order` 非 CANCELLED/VOID 按创建时间归期聚合；
  `ForecastRunService`（create/execute/recalibrate，执行失败落 FAILED 不抛 5xx，校准算 MAPE 无实际 `RUN_NO_ACTUAL`）
  + 控制器 5 端点（`/api/v1/forecast/runs`）。
- 前端：`services/forecast/forecast.ts` + `pages/Forecast/Runs/List.tsx`（列表/新建/详情/执行/校准）+ 路由/菜单/i18n。
- 验收：后端空库全量 **308 类 / 1817 条** 0 失败（bootstrap 390）；前端 120 文件 / 615 条全绿，tsc 0，build 成功。
  详见 `2026-12-29-iteration-4.55-verification.md`。
- 遗留：仅货量预测（未做运力/库存/采购预测与模型训练）；`demand.alert` 未自动转采购申请；不支持批次取消/重跑；
  小样本区间偏宽、无趋势/季节项。

### 4.56 — 多式联运分润与成本分摊（已完成，2026-12-30，§46）
- 新迁移 V66：5 表（`t_order_cost_item`、`t_profit_share_rule`、`t_order_profit_snapshot`、`t_profit_allocation_item`、
  `t_profit_share_item`）+ 编号 26 `PROFIT_SNAPSHOT:PFT` / 27 `COST_ITEM:CST` + 状态机 `PROFIT_SNAPSHOT` 3 条
  + 权限 327–335（`profit:cost|rule|snapshot:*`）+ 34 绑定（707–740）；4 个事件键（`profit.cost.recorded`/
  `profit.snapshot.completed`/`profit.snapshot.failed`/`profit.shared`）。
- 后端新模块 `lumen-profit`：`ProfitCalculator`（最大余数法分摊、ratio 6 位、毛利率、分润金额）、
  成本归集（币种/汇率折算）、分润规则（同合作方 ACTIVE 唯一、ACTIVE→DISABLED）、利润快照（版本自增、
  EQUAL/CUSTOM 权重、收入=RECEIVABLE 净额合计、成本行按段/公共池分类、SALES/CARRIER 规则匹配且合计>1 失败、
  失败清明细落 FAILED 不抛 5xx）+ 3 控制器 9 端点（`/api/v1/profit/*`）。
- 前端：`services/profit/profit.ts` + 3 页面（成本归集/分润规则/利润快照）+ 路由/菜单/i18n。
- 验收：后端空库全量 **316 类 / 1870 条** 0 失败（bootstrap IT 119/399）；前端 124 文件 / 638 条全绿，tsc 0，build 成功。
  详见 `2026-12-30-iteration-4.56-verification.md`。
- 遗留：不做 ERP 取数/税与汇兑损益/付款结算单/跨单分摊/自动按重量体积取数/多级代理链/分润冲销；
  快照 FAILED/COMPLETED 不可重算；规则无生效期/优先级/阶梯；公共成本仅单一 EQUAL/CUSTOM 基线。

### 4.57 — 通知真实渠道与事件触达（已完成，2026-12-31，§48）
- 新迁移 V67：模板表 `locale` 多语言改造（唯一键 `(tenant_id, code, channel, locale)`）+ 2 表（`t_notification_message`、
  `t_notification_unsubscribe`）+ 编号 28 `NOTIFICATION_MESSAGE:NTF` + 状态机 `NOTIFICATION_MESSAGE` 6 条
  + 权限 336–340（`notification:message|unsubscribe:*`）+ 19 绑定（741–759）+ 模板种子 22 行（id 2–23，5 场景中英）；
  4 个事件键（`notification.message.sent/failed/dead/read`）。
- 后端：真实渠道 `SmtpEmailProvider`（smtp 模式）/`HttpSmsProvider`/`HttpImProvider`（http 模式）与 Mock 开关；
  `NotificationMessageService`（模板 locale 回落、`${var}` 渲染、退订跳过、24h 去重、每日上限、失败退避 60-300-1800 →
  DEAD、手工重试、`notification_send_log` 逐次记录）；`NotificationInboxService`（收件箱/未读/已读/退订/恢复）；
  `NotificationRetryScheduler` 跨租户到期重试；5 事件订阅（订单状态/里程碑/异常升级含 SMS+内部邮箱/报价发出/订舱确认）；
  管理端消息记录与退订管理 2 控制器 + 客户门户 `/api/customer/notifications` 5 端点。
- 前端：admin 消息记录页/退订管理页/模板页 IN_APP+locale；customer 门户消息中心（未读、全部已读、退订邮件/短信）。
- 验收：后端空库全量 **325 类 / 1923 条** 0 失败（bootstrap IT 123/415）；admin-web 127 文件 / 651 条、
  customer-web 35 文件 / 231 条全绿，tsc 0，build 成功。详见 `2026-12-31-iteration-4.57-verification.md`。
- 遗留：真实 SMTP/短信/IM 账号与网关联调（部署方配置，默认 mock）、微信/WhatsApp/钉钉/飞书、
  模板可视化编辑、渠道自动回落、定时/延迟发送、批量发送与报表、站内信实时推送、管理员令牌瘦身（请求头 8KB 已放宽到 64KB）。

### 4.58 — 管理端订舱建单与状态动作闭环（已完成，2026-12-31，§49）
- 无新迁移（复用 V48 权限 207/208 与 `order:view` 172、V48 状态机）。
- 后端 `lumen-booking`：`BookingDtos.View` 追加 6 字段（VGM/SI/报关/危申报截关、网关尝试次数、最近网关错误）；
  `create` 增加渠道枚举（EDI/API/EMAIL/PHONE/WECHAT，空白缺省 EMAIL，非法 25001）与 requestId ≤64 校验；
  `BookingServiceTest` 12→17 条。
- 前端 `lumen-admin-web`：新增 `Booking/Form.tsx` 新建订舱页（委托单可搜索 Select、`?orderId=` 带入、5 个截关
  DateTimePicker、箱货 Form.List 危险品校验）+ `/booking/bookings/new` 路由；列表「新建订舱」、订单详情
  「创建订舱」（CONFIRMED/IN_OPERATION + `booking:create`）、订舱详情 4 截关 + 网关字段 + 「查看委托单」。
- 验收：后端空库全量 **325 类 / 1928 条** 0 失败（+5 条）；admin-web **128 文件 / 657 条**全绿（+1 文件 +6 条）；
  customer-web **35 文件 / 231 条**全绿（持平；串行 `--no-file-parallelism` 规避 vitest 1.6.1 Windows 并发写缓存 EPERM）。
  详见 `2026-12-31-iteration-4.58-verification.md`。
- 遗留：订舱编辑页（变更走 `amend`）、门户订舱（4.60）、BL/SI/Container 页签（4.59）、列表筛选器改版/批量操作、
  真实 EDI/API 渠道对接（`LoggingBookingGateway` 桩）、PDF 单证。

### 4.59 — 管理端提单 BL / 补料 SI / 集装箱节点（已完成，2026-12-31，§50）
- 无新迁移（复用 V48 权限 217–235 与 BL/SI/CONTAINER 状态机）。
- 后端 `lumen-booking`：`BlService`/`SiService`/`ContainerService` 加 `listByBooking`（id 倒序）；四个 DTO View 末尾
  纯追加字段（BL +10、Cargo +5、SI +9、Container +9）；新增 `GET /api/v1/bookings/{bookingId}/bls|sis|containers`
  （`bl:view`/`si:view`/`container:view`）；单测 `BlServiceTest` 7→9、`SiServiceTest` 5→7、`ContainerServiceTest` 5→7。
- 集成测试：新 `BookingDocumentApiIT` 4 条（空列表/全链路字段断言/前置守卫 25009/401）。
- 前端 `lumen-admin-web`：新 `services/booking/document.ts`（三组 service + 状态常量 + `CONTAINER_NEXT_ACTION`）；
  新 `pages/Booking/tabs/BlTab.tsx`/`SiTab.tsx`/`ContainerTab.tsx`；`Booking/Detail.tsx` 加 `提单 BL`/`补料 SI`/
  `集装箱` 页签（按查看权限过滤）；新 `document.test.ts` 6 条、`BookingDocuments.test.tsx` 4 条。
- 验收：后端空库全量 **326 类 / 1938 条** 0 失败（+1 类 +10 条）；admin-web **130 文件 / 667 条**全绿（+2 文件 +10 条）；
  customer-web **35 文件 / 231 条**全绿（持平）。详见 `2026-12-31-iteration-4.59-verification.md`。
- 遗留：门户端提单查看/确认/驳回（4.60）、BL 渲染/PDF 下载（仍 501）、改单费用对账、集装箱轨迹地图、
  单证独立详情/编辑页、集装箱批量推进、委托单下拉分页。

### 4.60 — 客户门户询价/报价与订舱/单证只读（已完成，2027-01-01，§51）
- 新迁移 V68：权限 341–343（`customer:booking:view` / `customer:si:view` / `customer:container:view`）+ 绑定 760–765
  （角色 1、14）；`PortalAuthService` 白名单、`PortalAuthServiceTest`、`OrderSchemaIT` 快照（上界 340→343）同步。
- 后端：`InquiryService.getOwned`、`QuotationService.listForCustomer`/`getVisibleOwned`（可见态 5 个、内部态 404）、
  `CustomerQuotationController` 增 `GET /api/customer/inquiries|quotations`；`BookingService.listForCustomer`/`getOwned`、
  新 `CustomerBookingController`（`/api/customer/bookings` list/get/bls/sis/containers，归属闸 403/25012）；新 `PortalReadOnlyApiIT` 4 条。
- 前端 `lumen-customer-web`：`portalQuotationService`/`portalBookingService`；`Quotation/List` + `Quotation/Detail`
  （自动已读、费用明细、接受/拒绝）；`Booking/List` + `Booking/Detail`（订舱信息 + 箱货 + 提单/补料/集装箱只读页签 +
  BL 确认/驳回）；路由 4 条、PortalLayout 菜单、zh/en locale；新测试 2 service + 4 页面 + PortalLayout 4 条。
- 验收：后端空库全量 **327 类 / 1950 条** 0 失败（+1 类 +12 条）；admin-web **130 文件 / 667 条**全绿（持平）；
  customer-web **41 文件 / 257 条**全绿（+6 文件 +26 条）。详见 `2027-01-01-iteration-4.60-verification.md`。
- 遗留：门户自助询价/新建询价页、报价 PDF、门户订舱写动作、补料/集装箱写操作、客户门户导出、多语言切换。

### 4.61 — CRM 服务工单最小闭环（已完成，2027-01-01，§52）
- 新迁移 V69：表 `t_crm_ticket` + `t_crm_ticket_log`；编号 29 `CRM_TICKET`（TK/yyyyMMdd/4 位/按日重置）；
  状态机 `CRM_TICKET` 7 条（NEW→ASSIGNED→IN_PROGRESS→RESOLVED→CLOSED，三态可 CANCELLED）；权限 344–351
  （`cs:ticket:list/view/create/assign/handle/close/escalate/rate`）+ 绑定 766–794（角色 1、8、9、10）；
  `OrderSchemaIT` 快照上界 343→351。
- 后端 `lumen-cs`：`CrmTicket`/`CrmTicketLog`/`CsTicketUserRow`、`CrmTicketMapper`/`CrmTicketLogMapper`/`CsTicketUserMapper`、
  `CrmTicketDtos`、`CsErrorCode` +5、`CrmTicketEvent` 8 子类（`CsEventTypeRegistrar` 注册）、`CrmTicketService`/`Impl`、
  `CrmTicketController`（`/api/v1/cs/tickets` 12 端点：列表/可分派人/详情/新建/分派/开始/解决/关闭/取消/升级/评价/备注）；
  `lumen-cs/pom.xml` 增 `lumen-numbering`；单测 `CrmTicketServiceTest` 23 条。
- 集成测试：新 `CrmTicketApiIT` 3 条（全链路流水、状态/参数/重复评价/升级上限守卫、401）、`CrmTicketOutboxIT` 1 条（7 事件 DONE）；
  `CsCrossModuleIT` 历史 `cs:%` 计数断言钉住 V25 原始 5 码（提交 `98739c92`）。
- 前端 `lumen-admin-web`：新 `services/cs/ticket.ts`；`pages/Cs/Tickets/List.tsx`（ProTable + 新建工单 Modal + 已升级标记）+
  `Detail.tsx`（Descriptions + 流水 Timeline + 分派/改派/开始/解决/升级/取消/满意度回访/关闭/备注）；路由 2 条、客服中心菜单、
  zh/en locale；新测试 3 文件 22 条。
- 验收：后端空库全量 **330 类 / 1977 条** 0 失败（+3 类 +27 条）；admin-web **133 文件 / 689 条**全绿（+3 文件 +22 条）；
  customer-web **41 文件 / 257 条**全绿（持平）。详见 `2027-01-01-iteration-4.61-verification.md`。
- 遗留：门户端自助建工单/进度查询/满意度评价、工单与派送异常/SLA 联动、工单 SLA 计时与超时升级、`crm.ticket.*` 通知订阅与模板、
  工单附件/导出/批量分派/合并关联、商机后置。

### 4.62 — 报价试算契约化 / 费用行手工编辑 / 跟踪手工入站（已完成，2027-01-01，§53）
- 无新迁移（复用 V46 `inquiry:compute`/`quotation:create`、V49 `tracking:ingest`）。
- 后端 `lumen-quotation`：`ComputeRequest`/`ComputeView` 契约化试算（币种缺省 CNY、折扣缺省 0、不落库、低毛利
  `needsApproval`）；`PUT /quotations/{id}/items`（`DRAFT`/`APPROVAL_REJECTED` 可编辑，后端重算金额/毛利，
  失败不污染草稿，`rateSource=MANUAL`，状态条件更新）；`submit` 补 `APPROVAL_REJECTED→PENDING_APPROVAL` 重提。
  单测 `QuotationServiceTest` 23 条（+11）。
- 集成测试：新 `QuotationTrialEditIT` 3 条（试算/编辑/驳回重提闭环/守卫）、新 `TrackingManualIngestIT` 3 条
  （MANUAL 发布 + `requestId` 幂等、容差丢弃、400/401）。
- 前端 `lumen-admin-web`：询价详情「试算报价」Drawer；报价详情「编辑费用行」Modal + 驳回重提按钮；
  跟踪列表「手工入站」Modal（`sourceType=MANUAL`、幂等 `requestId`）；`quotation.ts`/`tracking.ts` 新方法与类型；
  新测试 8 条。
- 验收：后端空库全量 **332 类 / 1994 条** 0 失败（+2 类 +17 条）；admin-web **133 文件 / 697 条**全绿（+8 条）；
  customer-web **41 文件 / 257 条**全绿（持平）。详见 `2027-01-01-iteration-4.62-verification.md`。
- 遗留：试算结果直接建草稿、费用行行级增量/乐观锁、`PERCENT` 附加费自动重算、手工入站批量导入与结果回显、
  试算/编辑审计日志。

### 4.63 — 分润结算单 / 对账 / 付款（已完成，2027-01-01，§54）
- 新迁移 V70：表 `t_profit_settlement` + `t_profit_settlement_line`；编号 30 `PROFIT_SETTLEMENT`
  （STL/yyyyMMdd/4 位/按日重置）；状态机 `PROFIT_SETTLEMENT` 4 条（DRAFT→CONFIRMED→PAID，
  DRAFT/CONFIRMED 可 CANCELLED）；权限 352–357（`profit:settlement:*`）+ 绑定 795–812
  （角色 1/13/11/12）；`OrderSchemaIT` 快照上界 351→357。
- 后端 `lumen-profit`：`ProfitSettlement`/`ProfitSettlementLine` + 2 Mapper、错误码 34011–34014、
  `ProfitEvent` +4 键（注册器 8 对）、`ProfitSettlementService`/`Impl`（聚合/排除已占用/币种一致/
  条件更新/cancel 释放明细）、`ProfitSettlementController` 6 端点；单测 `ProfitSettlementServiceTest`
  22 条、`ProfitEventTest` 8 键。
- 集成测试：新 `ProfitSettlementApiIT` 3 条（全链路/守卫/401）、`ProfitSettlementOutboxIT` 1 条
  （3 事件 DONE）。
- 前端 `lumen-admin-web`：`Settlements/List.tsx` + `Settlements/Detail.tsx`、路由/菜单/i18n、新测试 16 条。
- 验收：后端空库全量 **335 类 / 2020 条** 0 失败（+3 类 +26 条）；admin-web **135 文件 / 713 条**全绿
  （+2 文件 +16 条）；customer-web **41 文件 / 257 条**全绿（持平）。详见
  `2027-01-01-iteration-4.63-verification.md`。
- 遗留：快照多选 UI、争议调整单、退款/红冲、partner 名称解析、结算导出/批量、付款记录联动、分润冲销。

### 4.64 — 客户门户工单自助：建单 / 进度查询 / 满意度评价 / 补充说明（已完成，2027-01-02，§55）
- 无表变更（复用 V69）；新迁移 V71：权限 358–361（`customer:ticket:create/view/rate/comment`）
  + 绑定 813–816（角色 14 customer）；`OrderSchemaIT` 快照上界 357→361（角色 14 绑定 +4）。
- 后端 `lumen-cs`：pom 增 `lumen-customer`（仅用 `PortalIdentity`，无环）；`CsErrorCode`
  +`TICKET_CUSTOMER_MISMATCH(403001→403)`；`CrmTicketService.page` 增 `customerId` 过滤参数
  （管理端传 null 行为不变）；新 `CustomerTicketController`（`/api/customer/tickets` 5 端点：
  建单/我的工单/详情/评价/补充说明，身份一律取自 JWT，body 传 customerId 一律忽略，
  强制 `source=PORTAL`、不收 orderId/exceptionId；跨客户 403）；单测 +6
  （`CustomerTicketControllerTest` 5 条 + `CrmTicketServiceTest` 1 条）。
- **关键坑**：门户登录的 perms claim 来自 `PortalAuthService.CUSTOMER_PERMS` **硬编码常量**
  （与 `sys_role_permission` 两条独立通路），漏改则门户端点永远 403 且日志看不出原因——
  补 4 个 `customer:ticket:*`，`PortalAuthServiceTest` 漏斗测试同步扩展（containsExactlyInAnyOrder）。
- 集成测试：新 `CustomerTicketApiIT` 3 条（门户建单 PORTAL/customerId 强制 + outbox 事件 →
  列表仅本客户 → 管理端推进 → 评价一次/重复 409/409005 → 补充说明；跨客户 403/403001×3 端点 +
  越权无变更；401）。注：动作方法返回值只含新增那条流水（4.61 语义），全量流水走详情。
- 前端 `lumen-customer-web`：`portalTicketService.ts`（5 端点 + 4 组标签映射）；
  `pages/Tickets/TicketList.tsx`（列表 + 状态/关键词筛选 + 新建工单 Modal）+
  `TicketDetail.tsx`（Descriptions + 进度 Timeline + 满意度评价（仅 RESOLVED/CLOSED 未评价）+
  补充说明（未取消））；路由 2 条、侧边栏「我的工单」、zh/en；新测试 3 文件 13 条 +
  `PortalLayout` 菜单选中态 2 条。
- 验收：详见 `2027-01-02-iteration-4.64-verification.md`。
- 遗留：工单与派送异常/SLA 联动、工单 SLA 计时与超时升级、`crm.ticket.*` 通知订阅与模板、
  门户按单建工单（需校验订单归属）、工单附件/导出/批量分派/合并关联、商机后置。

### 4.65 — 工单通知接线：`crm.ticket.*` 订阅与模板（已完成，2027-01-02，§56）
- 无表/权限变更；新迁移 V72 仅 seed：通知模板 id 24..39 共 16 行
  （TICKET_CREATED 4、TICKET_STATUS 4、TICKET_ASSIGNED 2（IN_APP 仅指派人）、
  TICKET_ESCALATED 6（EMAIL/IN_APP/SMS × zh/en），唯一键 (tenant,code,channel,locale) 幂等 upsert）。
- 后端：`NotificationRecipientMapper` +`selectTicketCustomerId`/`selectTicketTitle`
  （事件不带 customerId/title，订阅器回查；ticketNo 事件已带）；新 bootstrap 适配层
  `CrmTicketNotificationSubscriber`（guard 失败隔离 + TenantContext 设置/恢复，
  同 4.57 `NotificationBizEventSubscriber` 语义）：
  created/started/resolved/closed/cancelled → 客户绑定用户 IN_APP+EMAIL；
  assigned → 指派人 IN_APP；escalated → 客户 +SMS + 内部邮箱 EMAIL；
  **rated 不通知**（设计决策：满意度是内部质量数据）。bizType=CRM_TICKET、dedupBase=eventId。
- 单测 `CrmTicketNotificationSubscriberTest` 7 条（矩阵/空接收方跳过/异常吞掉）；
  集成 `CrmTicketNotificationIT` 3 条（生命周期 13 行消息矩阵精确 + rated 静默 / escalated 6 行
  含内部邮箱与双用户 SMS / 无绑定客户跳过）；`NotificationSchemaIT` +ticketTemplateSeeds（V72 种子）。
- **坑**：awaitOutboxDone 的期望事件数按流程数——本片生命周期 6 事件（无 escalate），
  照抄 4.61 的 7 导致首轮超时。
- 前端无改动（消息中心/通知管理/模板管理页 4.57 已具备，seed 自动生效）。
- 验收：详见 `2027-01-02-iteration-4.65-verification.md`。
- 遗留：通知偏好订阅中心 UI（按事件类型细粒度退订）、工单 SLA 计时/超时升级（→ 4.66）。

### 4.66 — 工单 SLA：计时 / 超时升级 / 派送异常联动建单（已完成，2027-01-02，§57）
- 新迁移 V73：`t_ticket_sla_config`（租户×优先级 → 响应/解决分钟，唯一键，seed id 1..4：
  LOW 480/2880、NORMAL 240/1440、HIGH 120/720、URGENT 60/240）；`t_crm_ticket` 加 4 列
  （sla_response_deadline / sla_resolve_deadline / sla_response_breached / sla_resolve_breached）；
  `t_crm_ticket_log` 的 CHECK 约束补入 `SLA_BREACH`（V69 原 9 个 action 不含）。
- 后端：`TicketSlaPolicy`（create 钩子按 DB 时钟回填 deadline，无配置留 null）；
  `TicketSlaService.scan`（响应超时=deadline 过且未分派 / 解决超时=deadline 过；条件更新置位幂等 →
  `SLA_BREACH` 日志 → 首次且未升级自动 `escalate`（reason=SLA 超时自动升级，经 4.65 通知）；
  `TicketSlaEscalationScheduler` 每 5 分钟；`DeliveryExceptionTicketLinkListener` 监听
  `exception.escalated` 按 exceptionId 幂等建单（COMPLAINT/OTHER、severity→priority 映射、
  t_order 只读查 customerId、guard 吞异常）。
- **两个关键坑**：① JVM(UTC) 与 DB(+8) 时区错位 8 小时——SLA deadline 计算与超时判定统一改用
  `SELECT NOW(3)`（DB 会话时钟），单测用固定 DB_NOW 桩；② `t_crm_ticket_log.action` 其实有
  CHECK 约束（设计稿判断有误），`SLA_BREACH` 需 DROP/ADD CHECK 扩展。
- 前端 admin-web：工单 List 加「SLA」列（超时红 Tag/正常绿 Tag+解决时限）、Detail 加响应/解决时限行；
  customer-web 无改动。
- 测试：单测 +14（Policy 3/Service 6/Listener 5）；`TicketSlaIT` 2 条（URGENT deadline 180 分钟间隔 →
  老化 → scan 置位+日志+自动升级 level=1+`crm.ticket.escalated` outbox DONE → 二次 scan 幂等；
  联动建单勾稽+重复发布幂等）。
- 验收：详见 `2027-01-02-iteration-4.66-verification.md`。
- 遗留：工单 SLA 配置管理端 CRUD UI、营业时间/工作日历扣减、tracking 域异常 SLA（4.3 已有）
  与本片 CRM 工单 SLA 的配置统一。
