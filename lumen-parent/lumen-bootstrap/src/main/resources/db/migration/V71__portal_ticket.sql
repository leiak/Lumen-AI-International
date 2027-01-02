-- =============================================================
-- V71 — Iteration 4.64: 客户门户工单自助权限 (customer:ticket:*)
-- =============================================================
-- 背景: 4.61 落地 CRM 工单最小闭环 (V69, 管理端 12 端点) 但门户端无入口。
--   本迁移仅为门户自助面补权限码, 不建表、不动编号规则与状态机
--   (复用 V69 的 t_crm_ticket / t_crm_ticket_log / CRM_TICKET 状态机)。
--
-- 内容:
--   1. sys_permission       +4 行  (id 358..361 customer:ticket:*)
--   2. sys_role_permission  +4 行  (id 813..816, 角色 14 customer 绑全部)
--
-- 当前 id 占用 (V70 末态):
--   sys_permission        上限 357
--   sys_role_permission   上限 812
--   本次 +4 / +4 后上限 = 361 / 816. 安全.
--
-- 绑定说明 (对齐 V33 先例): 门户权限只绑角色 14 (customer),
--   不绑管理端角色 —— customer:ticket:* 端点只被门户 token 调用。
-- =============================================================

-- --------------------------- 权限 (358..361 共 4 个) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(358, 1, NULL, 'customer:ticket:create',  'API', '客户门户-建工单',   '/portal/tickets', 1120, 1, 0, 0, NOW(), NOW()),
(359, 1, NULL, 'customer:ticket:view',    'API', '客户门户-查工单',   '/portal/tickets', 1121, 1, 0, 0, NOW(), NOW()),
(360, 1, NULL, 'customer:ticket:rate',    'API', '客户门户-满意度评价', '/portal/tickets', 1122, 1, 0, 0, NOW(), NOW()),
(361, 1, NULL, 'customer:ticket:comment', 'API', '客户门户-补充说明',  '/portal/tickets', 1123, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (813..816 共 4 行) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- customer (14): 全部 4 个
(813, 1, 14, 358, NOW()),
(814, 1, 14, 359, NOW()),
(815, 1, 14, 360, NOW()),
(816, 1, 14, 361, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);

-- =============================================================
-- 备注:
--   - 全部 INSERT 带 ON DUPLICATE KEY UPDATE, 重跑幂等。
--   - OrderSchemaIT.EXPECTED_BINDINGS 须同步: 权限上界 357→361,
--     角色 14 绑定列表追加 358,359,360,361 (真实库 GROUP_CONCAT 重算)。
--   - 无 t_crm_ticket / 状态机 / 编号规则变更; 门户建单强制 source=PORTAL
--     由 CustomerTicketController 保证 (代码层, 非 seed 层)。
-- =============================================================
