-- 迭代 4.48 — 轻量只读供应商门户
-- 1) 用户-供应商绑定表 (仿 t_customer_user_link)
-- 2) 供应商角色 (id=19) + 三个只读权限 (296..298) + 绑定 (619..621)

CREATE TABLE IF NOT EXISTS t_supplier_user_link (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL COMMENT 'sys_user.id',
    supplier_id BIGINT NOT NULL COMMENT 't_purchase_supplier.id',
    is_primary TINYINT(1) NOT NULL DEFAULT 0 COMMENT '主账号标志',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_link_user_supplier (tenant_id, user_id, supplier_id, deleted),
    KEY idx_link_user (tenant_id, user_id, deleted),
    KEY idx_link_supplier (tenant_id, supplier_id, deleted)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商与登录用户多对多绑定 (4.48)';

-- --------------------------- 角色 19 ---------------------------
INSERT INTO sys_role (id, tenant_id, code, name, description, status, created_at, updated_at, deleted, version)
VALUES (19, 1, 'supplier', '供应商', '供应商门户登录, 自助查合同/订单/应付 (4.48)', 1, NOW(), NOW(), 0, 0)
ON DUPLICATE KEY UPDATE
    name = VALUES(name), description = VALUES(description);

-- --------------------------- 权限 (3: 296..298) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(296, 1, NULL, 'supplier:contract:view', 'API', '查看供应商合同', '/supplier/contracts', 1009, 1, 0, 0, NOW(), NOW()),
(297, 1, NULL, 'supplier:order:view',   'API', '查看供应商订单', '/supplier/orders',   1010, 1, 0, 0, NOW(), NOW()),
(298, 1, NULL, 'supplier:payable:view', 'API', '查看供应商应付', '/supplier/payables', 1011, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (3: 619..621) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(619, 1, 19, 296, NOW()),
(620, 1, 19, 297, NOW()),
(621, 1, 19, 298, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
