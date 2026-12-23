-- 迭代 4.51 — 采购合同电子签与版本化
-- 1) t_contract_version 版本快照 + 签署摘要
-- 2) t_contract_signature 双签凭据（BUYER + SUPPLIER）
-- 3) CONTRACT_VERSION 状态机、权限 301/302 + 绑定 626..629

CREATE TABLE IF NOT EXISTS t_contract_version (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    contract_id BIGINT NOT NULL COMMENT 't_purchase_contract.id',
    version_no INT NOT NULL COMMENT '版本号，从 1 递增',
    contract_amount DECIMAL(18,4) NOT NULL DEFAULT 0,
    currency_code VARCHAR(8) NOT NULL DEFAULT 'CNY',
    valid_from DATE NOT NULL,
    valid_to DATE NOT NULL,
    terms TEXT DEFAULT NULL COMMENT '合同条款',
    change_reason VARCHAR(255) NULL COMMENT '变更原因（v1 为 NULL）',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SIGNING/SIGNED/ACTIVE/SUPERSEDED/VOID',
    signing_digest CHAR(64) NULL COMMENT '规范化版本内容 SHA-256',
    signed_at DATETIME(3) NULL,
    activated_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cv_contract_version (tenant_id, contract_id, version_no),
    KEY idx_cv_status (tenant_id, contract_id, status),
    CONSTRAINT chk_cv_amount CHECK (contract_amount >= 0),
    CONSTRAINT chk_cv_dates CHECK (valid_to >= valid_from),
    CONSTRAINT chk_cv_status CHECK (status IN ('DRAFT','SIGNING','SIGNED','ACTIVE','SUPERSEDED','VOID'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购合同版本 (4.51)';

CREATE TABLE IF NOT EXISTS t_contract_signature (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    contract_id BIGINT NOT NULL,
    contract_version_id BIGINT NOT NULL COMMENT 't_contract_version.id',
    signer_role VARCHAR(16) NOT NULL COMMENT 'BUYER / SUPPLIER',
    signer_name VARCHAR(64) NOT NULL COMMENT '签署人姓名',
    signature_ref VARCHAR(128) NULL COMMENT '外部电子签平台流水号',
    signed_digest CHAR(64) NOT NULL COMMENT '签署时确认的版本摘要',
    signed_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cs_version_role (tenant_id, contract_version_id, signer_role),
    KEY idx_cs_contract (tenant_id, contract_id),
    CONSTRAINT chk_cs_role CHECK (signer_role IN ('BUYER','SUPPLIER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购合同电子签凭据 (4.51)';

-- --------------------------- 状态机 CONTRACT_VERSION ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('CONTRACT_VERSION', 0, 'DRAFT',     'SIGNING',    'submit',    'role:purchase_officer', '发起签署',   10, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'SIGNING',   'SIGNED',     'sign',      'role:purchase_officer', '双签完成',   20, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'SIGNED',    'ACTIVE',     'activate',  'role:purchase_officer', '版本生效',   30, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'ACTIVE',    'SUPERSEDED', 'supersede', 'system',                '被新版替代', 40, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'DRAFT',     'VOID',       'void',      'role:purchase_officer', '作废草稿',   50, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'SIGNING',   'VOID',       'void',      'role:purchase_officer', '作废签署中', 60, NOW(), NOW(), 0, 1),
('CONTRACT_VERSION', 0, 'SIGNED',    'VOID',       'void',      'role:purchase_officer', '作废已签',   70, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (2: 301..302) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(301, 1, NULL, 'purchase:contract_version:view', 'API', '查看合同版本', '/procurement/contract-versions', 1014, 1, 0, 0, NOW(), NOW()),
(302, 1, NULL, 'purchase:contract_version:sign', 'API', '维护合同签署', '/procurement/contract-versions', 1015, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (4: 626..629) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(626, 1, 1,  301, NOW()), (627, 1, 1,  302, NOW()),
(628, 1, 18, 301, NOW()), (629, 1, 18, 302, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
