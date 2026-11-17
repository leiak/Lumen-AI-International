-- 4.7 — 门户端货运委托单「自助编辑」权限 (customer:freight_order:update)
--
-- 背景: 4.6 的门户 5 个端点没有编辑 → 客户建单后不能自助改单, 只能提工单让客服代改。
-- 4.7 新增 PUT /api/customer/freight-order/{id} (仅 DRAFT 可编辑)。
--
-- ⚠️ 权限码有两条独立通路, 本迁移只管其中一条:
--    1) 本文件 (sys_permission + sys_role_permission) —— 门户侧（DB 侧）
--    2) PortalAuthService.CUSTOMER_PERMS (硬编码常量, 原样写进 JWT perms claim, 不查库)
--    漏改任何一条 → 对应端点永远 403, 且日志看不出原因。
--
-- id 186: 紧接 V42 的 182..185 (customer:freight_order:view/create/confirm/cancel)。
-- sort_order 1117: 门户端段当前最大 sort_order = 1116 (V42 的 182..185),
--    故取 1117。（门户端段历史占位: V33 的 1100..1106 / V36 的 1107..1109 /
--    V40 的 1110..1112 —— 其中 1101 / 1102 已是**空号**: V36 用
--    ON DUPLICATE KEY UPDATE sort_order = VALUES(sort_order) 把 id 160 / 161
--    的 sort_order 从 1101 / 1102 覆写成了 1107 / 1108。）
-- ⚠️ sys_permission 唯一键 uk_perm_tenant_code (tenant_id, code) —— 撞码会报
--    「重复插入」, 与「权限码写错了」毫无关系 (V37 踩过)。

-- 列清单照抄 V42 的写法 —— **version 这一列要显式给 0**。
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order,
                             status, version, deleted, created_at, updated_at)
VALUES (186, 1, NULL, 'customer:freight_order:update', 'API', '客户编辑货运委托单',
        '/portal/freight-order', 1117, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name),
    path = VALUES(path),
    sort_order = VALUES(sort_order);

-- 绑 role 14 (customer) —— 门户角色的权限行。V42 也是这么绑的
-- (门户端 4 个权限 182..185 只绑 role 14, 不绑 SUPER_ADMIN role 1)。
-- sys_role_permission 的 id 段紧接 V42 的 334..360 (本仓该表的 id 由迁移显式给值)。
--
-- ⚠️ **tenant_id 这一列必须显式给** —— V2__rbac.sql 里它是 `BIGINT NOT NULL`
--    且**没有默认值**, 漏掉它整个迁移会直接失败:
--      Field 'tenant_id' doesn't have a default value
INSERT INTO sys_role_permission (id, role_id, permission_id, tenant_id, created_at)
VALUES (361, 14, 186, 1, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id),
    permission_id = VALUES(permission_id);
