-- ============================================================
-- 迭代 4.20: 采购供应域 (Procurement Supply)
-- 号段盘点 (迁移前实测): sys_permission max=282,
--   sys_role_permission max=586, sys_number_rule max=13,
--   sys_role max=17
-- V1-V53 冻结, 本迁移只新增对象
-- ============================================================

CREATE TABLE IF NOT EXISTS t_purchase_supplier (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    supplier_no     VARCHAR(32)     NOT NULL,
    name            VARCHAR(128)    NOT NULL,
    contact_name    VARCHAR(64)     DEFAULT NULL,
    contact_phone   VARCHAR(32)     DEFAULT NULL,
    email           VARCHAR(128)    DEFAULT NULL,
    category        VARCHAR(32)     NOT NULL DEFAULT 'MATERIAL',
    supplier_status VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    payment_terms   VARCHAR(64)     DEFAULT NULL,
    remark          VARCHAR(255)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_supplier_no (tenant_id, supplier_no),
    KEY idx_supplier_status (tenant_id, supplier_status),
    CONSTRAINT chk_supplier_status CHECK (supplier_status IN ('ACTIVE','SUSPENDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购供应商';

CREATE TABLE IF NOT EXISTS t_purchase_contract (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    contract_no     VARCHAR(64)     NOT NULL,
    supplier_id     BIGINT          NOT NULL,
    contract_amount DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code   VARCHAR(8)      NOT NULL DEFAULT 'CNY',
    valid_from      DATE            NOT NULL,
    valid_to        DATE            NOT NULL,
    terms           TEXT            DEFAULT NULL,
    contract_status VARCHAR(20)     NOT NULL DEFAULT 'DRAFT',
    PRIMARY KEY (id),
    UNIQUE KEY uk_contract_no (tenant_id, contract_no),
    KEY idx_contract_supplier (tenant_id, supplier_id, contract_status),
    CONSTRAINT chk_contract_amount CHECK (contract_amount >= 0),
    CONSTRAINT chk_contract_dates CHECK (valid_to >= valid_from),
    CONSTRAINT chk_contract_status CHECK (contract_status IN ('DRAFT','ACTIVE','EXPIRED','VOID'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购合同';

CREATE TABLE IF NOT EXISTS t_purchase_request (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    pr_no           VARCHAR(32)     NOT NULL,
    request_id      VARCHAR(64)     NOT NULL,
    requested_by    BIGINT          NOT NULL,
    req_type        VARCHAR(32)     NOT NULL,
    budget_amount   DECIMAL(18,4)   NOT NULL DEFAULT 0,
    total_amount    DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code   VARCHAR(8)      NOT NULL DEFAULT 'CNY',
    request_status  VARCHAR(24)     NOT NULL DEFAULT 'DRAFT',
    approver_id     BIGINT          DEFAULT NULL,
    decision_at     DATETIME        DEFAULT NULL,
    decision_reason VARCHAR(255)    DEFAULT NULL,
    po_id           BIGINT          DEFAULT NULL,
    remark          VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pr_no (tenant_id, pr_no),
    UNIQUE KEY uk_pr_request (tenant_id, request_id),
    KEY idx_pr_status (tenant_id, request_status),
    CONSTRAINT chk_pr_budget CHECK (budget_amount >= 0),
    CONSTRAINT chk_pr_total CHECK (total_amount >= 0),
    CONSTRAINT chk_pr_status CHECK (request_status IN ('DRAFT','PENDING_APPROVAL','APPROVED','REJECTED','CONVERTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购申请';

CREATE TABLE IF NOT EXISTS t_purchase_request_item (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    pr_id           BIGINT          NOT NULL,
    sku             VARCHAR(64)     NOT NULL,
    item_name       VARCHAR(128)    DEFAULT NULL,
    qty             DECIMAL(18,4)   NOT NULL,
    unit_price      DECIMAL(18,4)   NOT NULL DEFAULT 0,
    amount          DECIMAL(18,4)   NOT NULL DEFAULT 0,
    uom             VARCHAR(16)     DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pr_item_sku (tenant_id, pr_id, sku),
    KEY idx_pr_item_pr (tenant_id, pr_id),
    CONSTRAINT chk_pr_item_qty CHECK (qty > 0),
    CONSTRAINT chk_pr_item_price CHECK (unit_price >= 0),
    CONSTRAINT chk_pr_item_amount CHECK (amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购申请明细';

CREATE TABLE IF NOT EXISTS t_purchase_order (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    po_no           VARCHAR(32)     NOT NULL,
    pr_id           BIGINT          DEFAULT NULL,
    supplier_id     BIGINT          NOT NULL,
    contract_id     BIGINT          DEFAULT NULL,
    po_status       VARCHAR(24)     NOT NULL DEFAULT 'DRAFT',
    order_amount    DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code   VARCHAR(8)      NOT NULL DEFAULT 'CNY',
    eta             DATE            DEFAULT NULL,
    received_at     DATETIME        DEFAULT NULL,
    cancel_reason   VARCHAR(255)    DEFAULT NULL,
    remark          VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_po_no (tenant_id, po_no),
    UNIQUE KEY uk_po_pr (tenant_id, pr_id),
    KEY idx_po_supplier (tenant_id, supplier_id, po_status),
    CONSTRAINT chk_po_amount CHECK (order_amount >= 0),
    CONSTRAINT chk_po_status CHECK (po_status IN ('DRAFT','PENDING_CONFIRM','CONFIRMED','PARTIAL_RECEIVED','RECEIVED','CLOSED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购订单';

CREATE TABLE IF NOT EXISTS t_purchase_order_item (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    po_id           BIGINT          NOT NULL,
    sku             VARCHAR(64)     NOT NULL,
    item_name       VARCHAR(128)    DEFAULT NULL,
    qty             DECIMAL(18,4)   NOT NULL,
    unit_price      DECIMAL(18,4)   NOT NULL DEFAULT 0,
    amount          DECIMAL(18,4)   NOT NULL DEFAULT 0,
    received_qty    DECIMAL(18,4)   NOT NULL DEFAULT 0,
    quality_status  VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    uom             VARCHAR(16)     DEFAULT NULL,
    remark          VARCHAR(255)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_po_item_sku (tenant_id, po_id, sku),
    KEY idx_po_item_po (tenant_id, po_id),
    CONSTRAINT chk_po_item_qty CHECK (qty > 0),
    CONSTRAINT chk_po_item_price CHECK (unit_price >= 0),
    CONSTRAINT chk_po_item_amount CHECK (amount >= 0),
    CONSTRAINT chk_po_item_received CHECK (received_qty >= 0),
    CONSTRAINT chk_po_item_quality CHECK (quality_status IN ('PENDING','QUALIFIED','UNQUALIFIED','REPLACE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购订单明细';

-- --------------------------- 编号规则 (id=14..17) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(14, 1, 'SUP', 'SUP', 'yyyyMMdd', 4, 'DAY', 0, '采购供应商编号'),
(15, 1, 'PC',  'PC',  'yyyyMMdd', 4, 'DAY', 0, '采购合同编号'),
(16, 1, 'PR',  'PR',  'yyyyMMdd', 6, 'DAY', 0, '采购申请单号'),
(17, 1, 'PO',  'PO',  'yyyyMMdd', 6, 'DAY', 0, '采购订单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed: PR 4 + PO 9 + CONTRACT 4 ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('PURCHASE_REQUEST','DRAFT','PENDING_APPROVAL','submit','role:requester','提交审批',10,0,NOW(),NOW(),0,1),
('PURCHASE_REQUEST','PENDING_APPROVAL','APPROVED','approve','role:approver','审批通过',20,0,NOW(),NOW(),0,1),
('PURCHASE_REQUEST','PENDING_APPROVAL','REJECTED','reject','role:approver','驳回',21,0,NOW(),NOW(),0,1),
('PURCHASE_REQUEST','APPROVED','CONVERTED','convert','role:purchase','转采购订单',30,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','DRAFT','PENDING_CONFIRM','submit','role:purchase','提交供应商',10,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','PENDING_CONFIRM','CONFIRMED','confirm','role:purchase','供应商确认',20,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','DRAFT','CANCELLED','cancel','role:purchase','取消',21,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','PENDING_CONFIRM','CANCELLED','cancel','role:purchase','取消',22,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','CONFIRMED','PARTIAL_RECEIVED','receive','role:warehouse','部分到货',30,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','CONFIRMED','RECEIVED','receive','role:warehouse','全部到货',31,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','PARTIAL_RECEIVED','PARTIAL_RECEIVED','receive','role:warehouse','继续分批到货',32,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','PARTIAL_RECEIVED','RECEIVED','receive','role:warehouse','补齐到货',33,0,NOW(),NOW(),0,1),
('PURCHASE_ORDER','RECEIVED','CLOSED','close','role:purchase','关单归档',40,0,NOW(),NOW(),0,1),
('PURCHASE_CONTRACT','DRAFT','ACTIVE','activate','role:purchase','生效',10,0,NOW(),NOW(),0,1),
('PURCHASE_CONTRACT','ACTIVE','EXPIRED','expire','system','到期',20,0,NOW(),NOW(),0,1),
('PURCHASE_CONTRACT','DRAFT','VOID','void','role:purchase','作废',21,0,NOW(),NOW(),0,1),
('PURCHASE_CONTRACT','ACTIVE','VOID','void','role:purchase','作废',22,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (7: 283..289) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(283,1,NULL,'purchase:supplier','API','供应商维护','/procurement',1901,1,0,0,NOW(),NOW()),
(284,1,NULL,'purchase:contract','API','采购合同维护','/procurement',1902,1,0,0,NOW(),NOW()),
(285,1,NULL,'purchase:request','API','采购申请与转单','/procurement',1903,1,0,0,NOW(),NOW()),
(286,1,NULL,'purchase:approve','API','采购审批','/procurement',1904,1,0,0,NOW(),NOW()),
(287,1,NULL,'purchase:order','API','采购订单操作','/procurement',1905,1,0,0,NOW(),NOW()),
(288,1,NULL,'purchase:receive','API','采购收货','/procurement',1906,1,0,0,NOW(),NOW()),
(289,1,NULL,'purchase:view','API','采购查询','/procurement',1907,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色 18: 采购专员 ---------------------------
INSERT INTO sys_role (id, tenant_id, code, name, description, status, version, deleted, created_at, updated_at)
VALUES (18, 1, 'purchase_officer', '采购专员', '供应商/合同/采购申请/订单/收货', 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), description = VALUES(description);

-- --------------------------- 角色绑定 (587..604) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 7 条
(587,1,1,283,NOW()),(588,1,1,284,NOW()),(589,1,1,285,NOW()),
(590,1,1,286,NOW()),(591,1,1,287,NOW()),(592,1,1,288,NOW()),
(593,1,1,289,NOW()),
-- purchase_officer (18): 6 条 (供应商/合同/申请/订单/收货/查询)
(594,1,18,283,NOW()),(595,1,18,284,NOW()),(596,1,18,285,NOW()),
(597,1,18,287,NOW()),(598,1,18,288,NOW()),(599,1,18,289,NOW()),
-- order_supervisor (17): 审批 + 查询 + 申请
(600,1,17,286,NOW()),(601,1,17,289,NOW()),(602,1,17,285,NOW()),
-- finance_manager (13): 查询 + 合同
(603,1,13,289,NOW()),(604,1,13,284,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
