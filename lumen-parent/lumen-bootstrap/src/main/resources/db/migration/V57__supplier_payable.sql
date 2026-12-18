-- ============================================================
-- 迭代 4.43 / 供应商应付域（批次 D 第三片）
-- V1-V56 冻结；本迁移新增 t_payable + SUPPLIER_PAYABLE 状态机 + AP 编号规则
--   + 2 权限 + 6 绑定
-- 号段盘点（4.42 后实测）: sys_permission max=291, sys_role_permission max=608,
--   sys_number_rule max=17, flyway 最新 V56
-- ============================================================

CREATE TABLE IF NOT EXISTS t_payable (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    payable_no      VARCHAR(32)     NOT NULL,
    po_id           BIGINT          NOT NULL,
    supplier_id     BIGINT          DEFAULT NULL,
    amount          DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code   VARCHAR(8)      NOT NULL DEFAULT 'CNY',
    status          VARCHAR(20)     NOT NULL DEFAULT 'OPEN',
    approved_at     DATETIME        DEFAULT NULL,
    paid_at         DATETIME        DEFAULT NULL,
    cancel_reason   VARCHAR(255)    DEFAULT NULL,
    remark          VARCHAR(255)    DEFAULT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payable_no (tenant_id, payable_no),
    UNIQUE KEY uk_payable_po (tenant_id, po_id),
    KEY idx_payable_supplier (tenant_id, supplier_id, status),
    CONSTRAINT chk_payable_amount CHECK (amount >= 0),
    CONSTRAINT chk_payable_status CHECK (status IN ('OPEN','APPROVED','PAID','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='供应商应付单';

-- --------------------------- 编号规则 (id=18) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (18, 1, 'AP', 'AP', 'yyyyMMdd', 4, 'DAY', 0, '供应商应付单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed: SUPPLIER_PAYABLE 4 条 ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('SUPPLIER_PAYABLE', 'OPEN',     'APPROVED',  'approve', 'role:finance_manager', '财务确认应付',   10, 0, NOW(), NOW(), 0, 1),
('SUPPLIER_PAYABLE', 'OPEN',     'CANCELLED', 'cancel',  'role:finance_manager', '取消应付',       20, 0, NOW(), NOW(), 0, 1),
('SUPPLIER_PAYABLE', 'APPROVED', 'PAID',      'pay',     'role:finance_ops',     '付款核销',       30, 0, NOW(), NOW(), 0, 1),
('SUPPLIER_PAYABLE', 'APPROVED', 'CANCELLED', 'cancel',  'role:finance_manager', '取消已确认应付', 31, 0, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (2: 292..293) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(292, 1, NULL, 'finance:payable:view',   'API', '查看供应商应付', '/finance/payables', 1007, 1, 0, 0, NOW(), NOW()),
(293, 1, NULL, 'finance:payable:manage', 'API', '维护供应商应付', '/finance/payables', 1008, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (6: 609..614) ---------------------------
-- SUPER_ADMIN(1)、finance_ops(11)、finance_manager(13) 各 2 条
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(609, 1, 1, 292, NOW()), (610, 1, 1, 293, NOW()),
(611, 1, 11, 292, NOW()), (612, 1, 11, 293, NOW()),
(613, 1, 13, 292, NOW()), (614, 1, 13, 293, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
