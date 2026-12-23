-- 迭代 4.50 — 采购质量扣款与退换索赔
-- 1) t_quality_claim 扣款单 (关联采购订单质检差异行 + 应付红冲核减)
-- 2) QCL 编号规则 (id=20)、QUALITY_CLAIM 状态机、权限 299/300 + 绑定 622..625

CREATE TABLE IF NOT EXISTS t_quality_claim (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    claim_no VARCHAR(64) NOT NULL COMMENT '扣款单号 QCL',
    po_id BIGINT NOT NULL COMMENT '采购订单 id',
    supplier_id BIGINT NOT NULL COMMENT '供应商 id',
    payable_id BIGINT NULL COMMENT '关联应付单 id (t_payable.id)',
    sku VARCHAR(64) NOT NULL COMMENT '质检差异 SKU',
    item_name VARCHAR(128) NULL COMMENT '品名',
    quality_status VARCHAR(20) NOT NULL COMMENT 'UNQUALIFIED / REPLACE',
    claim_qty DECIMAL(18,4) NOT NULL COMMENT '差异数量',
    unit_price DECIMAL(18,4) NOT NULL COMMENT '订单单价',
    penalty_rate DECIMAL(9,4) NOT NULL DEFAULT 1.0000 COMMENT '扣款比例 (0,1]',
    claim_amount DECIMAL(18,4) NOT NULL COMMENT '扣款金额 = qty*price*rate',
    currency_code VARCHAR(8) NOT NULL DEFAULT 'CNY',
    reason VARCHAR(255) NULL COMMENT '扣款事由',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/APPROVED/SETTLED/REJECTED',
    reject_reason VARCHAR(255) NULL COMMENT '驳回理由',
    submitted_at DATETIME(3) NULL,
    approved_at DATETIME(3) NULL,
    settled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_claim_no (tenant_id, claim_no),
    UNIQUE KEY uk_claim_po_sku (tenant_id, po_id, sku),
    KEY idx_claim_supplier (tenant_id, supplier_id, status),
    CONSTRAINT chk_claim_amount CHECK (claim_amount >= 0),
    CONSTRAINT chk_claim_penalty CHECK (penalty_rate > 0 AND penalty_rate <= 1),
    CONSTRAINT chk_claim_status CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','SETTLED','REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购质量扣款单 (4.50)';

-- --------------------------- 编号规则 (id=20) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (20, 1, 'QCL', 'QCL', 'yyyyMMdd', 4, 'DAY', 0, '采购质量扣款单号 (4.50)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 QUALITY_CLAIM ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('QUALITY_CLAIM', 0, 'DRAFT',     'SUBMITTED', 'submit',  'role:purchase_officer', '提交质量扣款',   10, NOW(), NOW(), 0, 1),
('QUALITY_CLAIM', 0, 'SUBMITTED', 'APPROVED',  'approve', 'role:finance_manager',  '审批质量扣款',   20, NOW(), NOW(), 0, 1),
('QUALITY_CLAIM', 0, 'SUBMITTED', 'REJECTED',  'reject',  'role:finance_manager',  '驳回质量扣款',   30, NOW(), NOW(), 0, 1),
('QUALITY_CLAIM', 0, 'APPROVED',  'SETTLED',   'settle',  'role:finance_ops',      '结算并红冲应付', 40, NOW(), NOW(), 0, 1),
('QUALITY_CLAIM', 0, 'APPROVED',  'REJECTED',  'reject',  'role:finance_manager',  '结算前驳回',     50, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (2: 299..300) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(299, 1, NULL, 'purchase:quality_claim:view',   'API', '查看质量扣款', '/procurement/quality-claims', 1012, 1, 0, 0, NOW(), NOW()),
(300, 1, NULL, 'purchase:quality_claim:manage', 'API', '维护质量扣款', '/procurement/quality-claims', 1013, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (4: 622..625) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(622, 1, 1,  299, NOW()), (623, 1, 1,  300, NOW()),
(624, 1, 18, 299, NOW()), (625, 1, 18, 300, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
