-- 4.60 — 客户门户订舱 / 补料 / 集装箱只读权限
--   customer:booking:view   门户看自己的订舱（列表/详情 + 单证归属闸）
--   customer:si:view        门户看自己订舱的补料列表
--   customer:container:view 门户看自己订舱的集装箱列表
-- 权限 341..343（3 个）+ 绑定 760..765（6 行：SUPER_ADMIN role 1 与 customer role 14）
-- 与 V46/V48 做法一致：权限码同时写入 PortalAuthService.CUSTOMER_PERMS（门户 JWT perms 来自硬编码常量，不查库）。

INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(341, 1, NULL, 'customer:booking:view',   'API', '客户查看自己的订舱',   '/portal/booking',   1115, 1, 0, 0, NOW(), NOW()),
(342, 1, NULL, 'customer:si:view',        'API', '客户查看自己的补料',   '/portal/si',        1116, 1, 0, 0, NOW(), NOW()),
(343, 1, NULL, 'customer:container:view', 'API', '客户查看自己的集装箱', '/portal/container', 1117, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- 角色 1 超级管理员：3
(760, 1, 1, 341, NOW()),
(761, 1, 1, 342, NOW()),
(762, 1, 1, 343, NOW()),
-- 角色 14 客户：3
(763, 1, 14, 341, NOW()),
(764, 1, 14, 342, NOW()),
(765, 1, 14, 343, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
