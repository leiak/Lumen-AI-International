-- 迭代 4.52 — 采购询比价与多轮报价（RFQ）
-- 1) t_rfq 询价单 + t_rfq_item 需求明细 + t_rfq_supplier 受邀供应商
-- 2) t_rfq_quote 报价（每轮每家一条）+ t_rfq_quote_item 报价明细
-- 3) RFQ（7 转换）/ RFQ_QUOTE（3 转换）状态机
-- 4) 编号规则 id=21 RFQ、权限 303/304 + 绑定 630..633

CREATE TABLE IF NOT EXISTS t_rfq (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    rfq_no VARCHAR(64) NOT NULL COMMENT '询价单号 RFQ',
    title VARCHAR(255) NOT NULL COMMENT '询价标题',
    pr_id BIGINT NULL COMMENT '关联采购申请 id（须 APPROVED）',
    currency_code VARCHAR(8) NOT NULL DEFAULT 'CNY',
    current_round INT NOT NULL DEFAULT 1 COMMENT '当前轮次，从 1 递增',
    deadline DATETIME(3) NULL COMMENT '报价截止时间',
    rfq_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/OPEN/CLOSED/AWARDED/CANCELLED',
    awarded_quote_id BIGINT NULL COMMENT '中标报价 id',
    awarded_supplier_id BIGINT NULL COMMENT '中标供应商 id',
    awarded_amount DECIMAL(18,4) NULL COMMENT '中标金额',
    po_id BIGINT NULL COMMENT '授标后生成的采购订单 id',
    cancel_reason VARCHAR(255) NULL COMMENT '取消原因',
    remark VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rfq_no (tenant_id, rfq_no),
    KEY idx_rfq_status (tenant_id, rfq_status),
    KEY idx_rfq_pr (tenant_id, pr_id),
    CONSTRAINT chk_rfq_round CHECK (current_round >= 1),
    CONSTRAINT chk_rfq_awarded_amount CHECK (awarded_amount IS NULL OR awarded_amount >= 0),
    CONSTRAINT chk_rfq_status CHECK (rfq_status IN ('DRAFT','OPEN','CLOSED','AWARDED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购询比价单 (4.52)';

CREATE TABLE IF NOT EXISTS t_rfq_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    rfq_id BIGINT NOT NULL COMMENT 't_rfq.id',
    sku VARCHAR(64) NOT NULL,
    item_name VARCHAR(128) NULL,
    qty DECIMAL(18,4) NOT NULL,
    uom VARCHAR(16) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rfq_item_sku (tenant_id, rfq_id, sku),
    CONSTRAINT chk_rfq_item_qty CHECK (qty > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购询价需求明细 (4.52)';

CREATE TABLE IF NOT EXISTS t_rfq_supplier (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    rfq_id BIGINT NOT NULL COMMENT 't_rfq.id',
    supplier_id BIGINT NOT NULL COMMENT 't_purchase_supplier.id',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rfq_supplier (tenant_id, rfq_id, supplier_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购询价受邀供应商 (4.52)';

CREATE TABLE IF NOT EXISTS t_rfq_quote (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    rfq_id BIGINT NOT NULL COMMENT 't_rfq.id',
    round_no INT NOT NULL COMMENT '轮次',
    supplier_id BIGINT NOT NULL COMMENT 't_purchase_supplier.id',
    total_amount DECIMAL(18,4) NOT NULL DEFAULT 0 COMMENT '报价合计',
    currency_code VARCHAR(8) NOT NULL DEFAULT 'CNY',
    lead_days INT NULL COMMENT '交期天数',
    valid_until DATE NULL COMMENT '报价有效期',
    quote_status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' COMMENT 'SUBMITTED/WITHDRAWN/AWARDED/NOT_AWARDED',
    revision INT NOT NULL DEFAULT 1 COMMENT '同轮修订次数',
    remark VARCHAR(500) NULL,
    submitted_at DATETIME(3) NULL COMMENT '最近提交/修订时间',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rfq_quote (tenant_id, rfq_id, round_no, supplier_id),
    KEY idx_rfq_quote_supplier (tenant_id, supplier_id),
    CONSTRAINT chk_rfq_quote_round CHECK (round_no >= 1),
    CONSTRAINT chk_rfq_quote_amount CHECK (total_amount >= 0),
    CONSTRAINT chk_rfq_quote_lead CHECK (lead_days IS NULL OR lead_days >= 0),
    CONSTRAINT chk_rfq_quote_revision CHECK (revision >= 1),
    CONSTRAINT chk_rfq_quote_status CHECK (quote_status IN ('SUBMITTED','WITHDRAWN','AWARDED','NOT_AWARDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购询价供应商报价 (4.52)';

CREATE TABLE IF NOT EXISTS t_rfq_quote_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    quote_id BIGINT NOT NULL COMMENT 't_rfq_quote.id',
    sku VARCHAR(64) NOT NULL,
    item_name VARCHAR(128) NULL,
    qty DECIMAL(18,4) NOT NULL,
    unit_price DECIMAL(18,4) NOT NULL,
    amount DECIMAL(18,4) NOT NULL,
    uom VARCHAR(16) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_rfq_quote_item (tenant_id, quote_id, sku),
    CONSTRAINT chk_rfq_quote_item_qty CHECK (qty > 0),
    CONSTRAINT chk_rfq_quote_item_price CHECK (unit_price >= 0),
    CONSTRAINT chk_rfq_quote_item_amount CHECK (amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购询价报价明细 (4.52)';

-- --------------------------- 编号规则 (id=21) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (21, 1, 'RFQ', 'RFQ', 'yyyyMMdd', 4, 'DAY', 0, '采购询比价单号 (4.52)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 RFQ / RFQ_QUOTE ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('RFQ', 0, 'DRAFT',   'OPEN',      'open',       'role:purchase_officer', '发布询价',     10, NOW(), NOW(), 0, 1),
('RFQ', 0, 'OPEN',    'CLOSED',    'closeRound', 'role:purchase_officer', '截止本轮报价', 20, NOW(), NOW(), 0, 1),
('RFQ', 0, 'CLOSED',  'OPEN',      'nextRound',  'role:purchase_officer', '开启下一轮',   30, NOW(), NOW(), 0, 1),
('RFQ', 0, 'CLOSED',  'AWARDED',   'award',      'role:purchase_officer', '授标',         40, NOW(), NOW(), 0, 1),
('RFQ', 0, 'DRAFT',   'CANCELLED', 'cancel',     'role:purchase_officer', '取消草稿',     50, NOW(), NOW(), 0, 1),
('RFQ', 0, 'OPEN',    'CANCELLED', 'cancel',     'role:purchase_officer', '取消询价中',   60, NOW(), NOW(), 0, 1),
('RFQ', 0, 'CLOSED',  'CANCELLED', 'cancel',     'role:purchase_officer', '取消已截止',   70, NOW(), NOW(), 0, 1),
('RFQ_QUOTE', 0, 'SUBMITTED', 'WITHDRAWN',   'withdraw', 'role:purchase_officer', '撤回报价', 10, NOW(), NOW(), 0, 1),
('RFQ_QUOTE', 0, 'SUBMITTED', 'AWARDED',     'award',    'role:purchase_officer', '中标',     20, NOW(), NOW(), 0, 1),
('RFQ_QUOTE', 0, 'SUBMITTED', 'NOT_AWARDED', 'notAward', 'role:purchase_officer', '未中标',   30, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (2: 303..304) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(303, 1, NULL, 'purchase:rfq:view',   'API', '查看询比价', '/procurement/rfqs', 1016, 1, 0, 0, NOW(), NOW()),
(304, 1, NULL, 'purchase:rfq:manage', 'API', '维护询比价', '/procurement/rfqs', 1017, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (4: 630..633) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(630, 1, 1,  303, NOW()), (631, 1, 1,  304, NOW()),
(632, 1, 18, 303, NOW()), (633, 1, 18, 304, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
