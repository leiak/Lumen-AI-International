# 项目长期记忆：Lumen 国际物流

## Git 推送约定（2026-12-12 用户明确）

- **任务完成即推送**：每个迭代/任务做完（开发 + 全量回归 + 执行记录 + 本地提交）后直接 `git push origin main`，不再询问用户是否推送。
- 推送后核验 `HEAD == origin/main`、`ahead=0`、工作区干净。
- 只在用户当次明确要求「先别推」时才跳过。
- 当前开发模式：直接在 `main` 分支开发（不切 feature 分支），全程 superpowers TDD 流程。

## 迭代节奏与基线

- 每片新业务固定套路：spec + plan → T1 模块骨架/新迁移（先 RED 缺表）→ 事件注册 → 服务/状态机 → 控制器/门户 → 端到端 outbox IT → 全量回归执行记录。
- V1–V50 冻结，新增迁移按序号递增（4.14=V48, 4.15=V49, 4.16=V50, 4.17=V51）。
- 错误码分段：报价 24xxx(实际以仓库为准)、订舱 25001+、跟踪 26001+、报关 27001+、段 28001+；WMS 50001+（4.54 用到 50018–50031）。
- 迁移序号：4.54=V64（WMS 库内作业：6 表 + 编号 22–24 + 权限 305–321 + 绑定 634–690）。
- 注解 `@Insert` 行表不会回填自增 id，需 `@Options(useGeneratedKeys = true, keyProperty = "id")`（MyBatis-Plus `BaseMapper.insert` 才会自动处理）。
- admin-web 新 service 用 `asData<T>(request.get<R<T>>(...))` 收窄返回类型（对齐 4.52 `rfq.ts`），否则 `tsc` 把返回值当 AxiosResponse；WMS 页面测试用 `renderPage` + mock service 模块（含 PERMS 常量）。
- outbox 事件键全局唯一，逐键一个嵌套事件子类并注册；已占用 `milestone.reached`/`exception.escalated`，新域用自己前缀。
- RBAC 快照在 `OrderSchemaIT.EXPECTED_BINDINGS`，每片新权限须用真实库 `GROUP_CONCAT` 重算并同步 `group_concat_max_len`。

## 测试环境

- Docker 不可用；IT 走本地 MySQL/Redis 复用模式：`-Dlumen.test.reuse-containers=true -Dlumen.test.mysql.port=3306`。
- 固定排除：Docker 依赖测试（`BillingRuleMapperTest`/`MasterDataIT`/`WmsInventoryServiceTest`）与本地时区冲突的 `OutboxDeliverySemanticsIT#claim_refreshesUpdatedAt_withDbClock`。
- Maven 本地仓：`-Dmaven.repo.local=D:/repository`。
- 全量 `mvn test` 下 bootstrap 的 IT 由 surefire 执行，统计类/条数以本次日志逐类汇总或 `target/surefire-reports` 为准；`target/failsafe-reports` 可能残留定向 `mvn verify` 的旧报告造成多计。
- 跨模块事件监听器一律用 `@EventListener` 并自行保存/设置/恢复 `TenantContext`；`delivery_exception.state_changed` 的 `type/fromState/toState` 需先过滤（如 REJECTED 仅处理 `fromState==null && toState==OPEN` 新建事件）防重放/重复联动。
