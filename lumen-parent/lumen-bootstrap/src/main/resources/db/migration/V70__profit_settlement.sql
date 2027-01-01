-- 迭代 4.63 — 分润结算单 / 对账 / 付款
-- 1) t_profit_settlement        分润结算单（按合作方聚合 COMPLETED 快照的分润明细）
-- 2) t_profit_settlement_line   结算明细行（勾稽 share_item，cancel 逻辑删行释放可重结算）
-- 3) 编号规则 id=30（PROFIT_SETTLEMENT / STL）
-- 4) 状态机 PROFIT_SETTLEMENT（4 条：confirm/pay/cancel×2）
-- 5) 权限 352..357(6) + 绑定 795..812(12)

CREATE TABLE IF NOT EXISTS t_profit_settlement (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    settlement_no   VARCHAR(32)     NOT NULL COMMENT '结算单号 STL-yyyyMMdd-0001',
    partner_type    VARCHAR(16)     NOT NULL COMMENT 'CARRIER=承运商 / SALES=销售',
    partner_id      BIGINT          NOT NULL,
    snapshot_count  INT             NOT NULL DEFAULT 0 COMMENT '涉及快照数（去重）',
    share_total     DECIMAL(18,4)   NOT NULL DEFAULT 0 COMMENT '分润合计=Σ行 share_amount',
    currency_code   CHAR(3)         NOT NULL DEFAULT 'CNY',
    status          VARCHAR(16)     NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/CONFIRMED/PAID/CANCELLED',
    confirmed_at    DATETIME(3)     NULL,
    confirmed_by    BIGINT          NULL,
    paid_at         DATETIME(3)     NULL,
    payment_ref     VARCHAR(64)     NULL COMMENT '付款凭证号',
    cancel_reason   VARCHAR(500)    NULL,
    remark          VARCHAR(500)    NULL,
    created_by      BIGINT          NULL,
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    deleted         TINYINT(1)      NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_profit_settle_no (tenant_id, settlement_no),
    KEY idx_profit_settle_partner (tenant_id, partner_type, partner_id, status),
    KEY idx_profit_settle_status (tenant_id, status),
    CONSTRAINT chk_profit_settle_partner CHECK (partner_type IN ('CARRIER','SALES')),
    CONSTRAINT chk_profit_settle_status CHECK (status IN ('DRAFT','CONFIRMED','PAID','CANCELLED')),
    CONSTRAINT chk_profit_settle_total CHECK (share_total >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分润结算单 (4.63)';

CREATE TABLE IF NOT EXISTS t_profit_settlement_line (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    settlement_id   BIGINT          NOT NULL COMMENT 't_profit_settlement.id',
    share_item_id   BIGINT          NOT NULL COMMENT 't_profit_share_item.id（服务层防重：deleted=0 行占用）',
    snapshot_id     BIGINT          NOT NULL COMMENT 't_order_profit_snapshot.id',
    order_id        BIGINT          NOT NULL COMMENT 't_order.id',
    snapshot_no     VARCHAR(32)     NOT NULL,
    rule_id         BIGINT          NOT NULL,
    partner_type    VARCHAR(16)     NOT NULL,
    partner_id      BIGINT          NOT NULL,
    share_base      DECIMAL(18,4)   NOT NULL,
    share_rate      DECIMAL(9,6)    NOT NULL,
    share_amount    DECIMAL(18,4)   NOT NULL,
    currency_code   CHAR(3)         NOT NULL DEFAULT 'CNY',
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    deleted         TINYINT(1)      NOT NULL DEFAULT 0 COMMENT 'cancel 时置 1 释放明细',
    version         INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    KEY idx_profit_settle_line_settle (tenant_id, settlement_id),
    KEY idx_profit_settle_line_item (tenant_id, share_item_id),
    CONSTRAINT chk_profit_settle_line_amount CHECK (share_amount >= 0 AND share_base >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分润结算明细行 (4.63)';

-- --------------------------- 编号规则 (id=30) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(30, 1, 'PROFIT_SETTLEMENT', 'STL', 'yyyyMMdd', 4, 'DAY', 0, '分润结算单号 (4.63)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 PROFIT_SETTLEMENT (4 条) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('PROFIT_SETTLEMENT', 0, 'DRAFT',     'CONFIRMED', 'confirm', 'system', '对账确认',      10, NOW(), NOW(), 0, 1),
('PROFIT_SETTLEMENT', 0, 'CONFIRMED', 'PAID',      'pay',     'system', '登记付款',      20, NOW(), NOW(), 0, 1),
('PROFIT_SETTLEMENT', 0, 'DRAFT',     'CANCELLED', 'cancel',  'system', '取消（草稿）',  30, NOW(), NOW(), 0, 1),
('PROFIT_SETTLEMENT', 0, 'CONFIRMED', 'CANCELLED', 'cancel',  'system', '取消（已确认）',40, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (352..357 共 6 个) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(352, 1, NULL, 'profit:settlement:list',    'API', '分润结算-列表',     '/profit/settlements', 1110, 1, 0, 0, NOW(), NOW()),
(353, 1, NULL, 'profit:settlement:view',    'API', '分润结算-详情',     '/profit/settlements', 1111, 1, 0, 0, NOW(), NOW()),
(354, 1, NULL, 'profit:settlement:create',  'API', '分润结算-新建',     '/profit/settlements', 1112, 1, 0, 0, NOW(), NOW()),
(355, 1, NULL, 'profit:settlement:confirm', 'API', '分润结算-对账确认', '/profit/settlements', 1113, 1, 0, 0, NOW(), NOW()),
(356, 1, NULL, 'profit:settlement:pay',     'API', '分润结算-付款',     '/profit/settlements', 1114, 1, 0, 0, NOW(), NOW()),
(357, 1, NULL, 'profit:settlement:cancel',  'API', '分润结算-取消',     '/profit/settlements', 1115, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (795..812 共 12 行) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 6
(795, 1, 1, 352, NOW()), (796, 1, 1, 353, NOW()), (797, 1, 1, 354, NOW()),
(798, 1, 1, 355, NOW()), (799, 1, 1, 356, NOW()), (800, 1, 1, 357, NOW()),
-- finance_manager (13): 6
(801, 1, 13, 352, NOW()), (802, 1, 13, 353, NOW()), (803, 1, 13, 354, NOW()),
(804, 1, 13, 355, NOW()), (805, 1, 13, 356, NOW()), (806, 1, 13, 357, NOW()),
-- finance_ops (11): 3（list/view/create）
(807, 1, 11, 352, NOW()), (808, 1, 11, 353, NOW()), (809, 1, 11, 354, NOW()),
-- finance_reviewer (12): 3（list/view/confirm）
(810, 1, 12, 352, NOW()), (811, 1, 12, 353, NOW()), (812, 1, 12, 355, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
