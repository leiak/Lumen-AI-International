-- ============================================================
-- 迭代 4.42 / 枢纽与装卸资源 CRUD（批次 D 第二片）
-- V1-V55 冻结；本迁移只新增维护类权限与角色绑定，零表结构变更、零编号规则、零状态机
-- 号段盘点 (迁移前实测): sys_permission max=289, sys_role_permission max=604
-- ============================================================

-- --------------------------- 权限 (2: 290..291) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(290,1,NULL,'handling:hub:manage','API','转运枢纽维护','/handling',1707,1,0,0,NOW(),NOW()),
(291,1,NULL,'handling:resource:manage','API','装卸资源维护','/handling/resources',1708,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (4: 605..608) ---------------------------
-- SUPER_ADMIN (1) 与 order_supervisor (17，V52 已绑 handling:resource 调度码) 各 2 条
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(605,1,1,290,NOW()),(606,1,1,291,NOW()),
(607,1,17,290,NOW()),(608,1,17,291,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
