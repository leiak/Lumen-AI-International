-- 迭代 4.56 — 多式联运分润与成本分摊
-- 1) t_order_cost_item         订单成本归集行（段直接成本 / 订单级公共池）
-- 2) t_profit_share_rule       分润规则（CARRIER/SALES，比例 0<r<=1）
-- 3) t_order_profit_snapshot   委托单利润快照（PENDING→RUNNING→COMPLETED/FAILED）
-- 4) t_profit_allocation_item  段级分摊明细（收入/成本/毛利，精确勾稽）
-- 5) t_profit_share_item       分润明细（按规则×基数×比例）
-- 6) 编号规则 id=26/27（PROFIT_SNAPSHOT/PFT、COST_ITEM/CST）
-- 7) 状态机 PROFIT_SNAPSHOT(3 条，守卫 role:finance_manager)
-- 8) 权限 327..335(9) + 绑定 707..740(34)

CREATE TABLE IF NOT EXISTS t_order_cost_item (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    cost_no         VARCHAR(32)     NOT NULL COMMENT '成本单号 CST-yyyyMMdd-0001',
    order_id        BIGINT          NOT NULL COMMENT 't_order.id',
    segment_id      BIGINT          NULL COMMENT 't_order_segment.id；NULL=订单级公共成本（待分摊）',
    cost_type       VARCHAR(20)     NOT NULL COMMENT 'FREIGHT/PORT/TRUCKING/CUSTOMS/HANDLING/WAREHOUSE/OTHER',
    amount          DECIMAL(18,4)   NOT NULL COMMENT '原币金额',
    currency_code   CHAR(3)         NOT NULL DEFAULT 'CNY',
    exchange_rate   DECIMAL(18,6)   NOT NULL DEFAULT 1 COMMENT '原币→委托单结算币种汇率',
    base_amount     DECIMAL(18,4)   NOT NULL COMMENT '本币金额=amount*exchange_rate',
    remark          VARCHAR(500)    NULL,
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    deleted         TINYINT(1)      NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cost_item_no (tenant_id, cost_no),
    KEY idx_cost_item_order (tenant_id, order_id),
    CONSTRAINT chk_cost_item_amount CHECK (amount > 0),
    CONSTRAINT chk_cost_item_rate CHECK (exchange_rate > 0),
    CONSTRAINT chk_cost_item_base CHECK (base_amount >= 0),
    CONSTRAINT chk_cost_item_type CHECK (cost_type IN ('FREIGHT','PORT','TRUCKING','CUSTOMS','HANDLING','WAREHOUSE','OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='订单成本归集行 (4.56)';

CREATE TABLE IF NOT EXISTS t_profit_share_rule (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    rule_name       VARCHAR(64)     NOT NULL,
    partner_type    VARCHAR(16)     NOT NULL COMMENT 'CARRIER=承运商 / SALES=销售',
    partner_id      BIGINT          NOT NULL COMMENT 'carrier_id 或 sys_user.id',
    share_rate      DECIMAL(9,6)    NOT NULL COMMENT '分润比例 (0,1]',
    status          VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    remark          VARCHAR(500)    NULL,
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    deleted         TINYINT(1)      NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    KEY idx_profit_rule_partner (tenant_id, partner_type, partner_id, status),
    CONSTRAINT chk_profit_rule_partner_type CHECK (partner_type IN ('CARRIER','SALES')),
    CONSTRAINT chk_profit_rule_rate CHECK (share_rate > 0 AND share_rate <= 1),
    CONSTRAINT chk_profit_rule_status CHECK (status IN ('ACTIVE','DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分润规则 (4.56)';

CREATE TABLE IF NOT EXISTS t_order_profit_snapshot (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    snapshot_no         VARCHAR(32)     NOT NULL COMMENT '利润快照单号 PFT-yyyyMMdd-0001',
    order_id            BIGINT          NOT NULL COMMENT 't_order.id',
    snapshot_version    INT             NOT NULL DEFAULT 1 COMMENT '同一委托单从 1 递增',
    basis               VARCHAR(16)     NOT NULL COMMENT 'EQUAL=按段均分 / CUSTOM=自定义权重',
    status              VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/FAILED',
    revenue_amount      DECIMAL(18,4)   NOT NULL DEFAULT 0 COMMENT '收入（应收暂估净额合计）',
    cost_amount         DECIMAL(18,4)   NOT NULL DEFAULT 0 COMMENT '成本（成本行本币合计）',
    gross_profit        DECIMAL(18,4)   NOT NULL DEFAULT 0 COMMENT '毛利=收入-成本',
    gross_margin_pct    DECIMAL(9,4)    NOT NULL DEFAULT 0 COMMENT '毛利率(%)=毛利*100/收入（收入=0 时为 0）',
    share_total         DECIMAL(18,4)   NOT NULL DEFAULT 0 COMMENT '分润合计',
    currency_code       CHAR(3)         NOT NULL DEFAULT 'CNY',
    fx_rate             DECIMAL(18,6)   NOT NULL DEFAULT 1 COMMENT '委托单锁定汇率（为空取 1）',
    basis_detail        VARCHAR(1000)   NULL COMMENT 'CUSTOM 权重明细: segmentId=weight,...（按 id 升序）',
    fail_reason         VARCHAR(255)    NULL,
    computed_at         DATETIME(3)     NULL,
    remark              VARCHAR(500)    NULL,
    created_at          DATETIME(3)     NOT NULL,
    updated_at          DATETIME(3)     NOT NULL,
    deleted             TINYINT(1)      NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_profit_snapshot_no (tenant_id, snapshot_no),
    UNIQUE KEY uk_profit_snapshot_version (tenant_id, order_id, snapshot_version),
    KEY idx_profit_snapshot_status (tenant_id, status),
    CONSTRAINT chk_profit_snapshot_status CHECK (status IN ('PENDING','RUNNING','COMPLETED','FAILED')),
    CONSTRAINT chk_profit_snapshot_basis CHECK (basis IN ('EQUAL','CUSTOM')),
    CONSTRAINT chk_profit_snapshot_amounts CHECK (revenue_amount >= 0 AND cost_amount >= 0),
    CONSTRAINT chk_profit_snapshot_profit CHECK (gross_profit = revenue_amount - cost_amount),
    CONSTRAINT chk_profit_snapshot_share CHECK (share_total >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='委托单利润快照 (4.56)';

CREATE TABLE IF NOT EXISTS t_profit_allocation_item (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    snapshot_id         BIGINT          NOT NULL COMMENT 't_order_profit_snapshot.id',
    segment_id          BIGINT          NOT NULL COMMENT 't_order_segment.id',
    segment_no_label    VARCHAR(32)     NULL,
    segment_mode        VARCHAR(16)     NOT NULL,
    basis_value         DECIMAL(18,4)   NOT NULL COMMENT '分摊权重（EQUAL=1 / CUSTOM=传入权重）',
    ratio               DECIMAL(9,6)    NOT NULL COMMENT '权重占比',
    revenue_allocated   DECIMAL(18,4)   NOT NULL COMMENT '分摊收入',
    direct_cost         DECIMAL(18,4)   NOT NULL COMMENT '段直接成本',
    shared_cost         DECIMAL(18,4)   NOT NULL COMMENT '分摊的公共成本',
    cost_allocated      DECIMAL(18,4)   NOT NULL COMMENT '成本合计=direct+shared',
    gross_profit        DECIMAL(18,4)   NOT NULL COMMENT '段毛利=revenue-cost',
    created_at          DATETIME(3)     NOT NULL,
    updated_at          DATETIME(3)     NOT NULL,
    deleted             TINYINT(1)      NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_profit_alloc_segment (snapshot_id, segment_id),
    CONSTRAINT chk_profit_alloc_basis CHECK (basis_value > 0),
    CONSTRAINT chk_profit_alloc_ratio CHECK (ratio > 0 AND ratio <= 1),
    CONSTRAINT chk_profit_alloc_amounts CHECK (revenue_allocated >= 0 AND direct_cost >= 0 AND shared_cost >= 0),
    CONSTRAINT chk_profit_alloc_cost CHECK (cost_allocated = direct_cost + shared_cost),
    CONSTRAINT chk_profit_alloc_gross CHECK (gross_profit = revenue_allocated - cost_allocated)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='段级成本分摊明细 (4.56)';

CREATE TABLE IF NOT EXISTS t_profit_share_item (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    snapshot_id     BIGINT          NOT NULL COMMENT 't_order_profit_snapshot.id',
    rule_id         BIGINT          NOT NULL COMMENT 't_profit_share_rule.id',
    partner_type    VARCHAR(16)     NOT NULL,
    partner_id      BIGINT          NOT NULL,
    share_base      DECIMAL(18,4)   NOT NULL COMMENT '分润基数=max(毛利,0)',
    share_rate      DECIMAL(9,6)    NOT NULL,
    share_amount    DECIMAL(18,4)   NOT NULL COMMENT '分润金额=share_base*share_rate',
    created_at      DATETIME(3)     NOT NULL,
    updated_at      DATETIME(3)     NOT NULL,
    deleted         TINYINT(1)      NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_profit_share_rule (snapshot_id, rule_id),
    CONSTRAINT chk_profit_share_base CHECK (share_base >= 0),
    CONSTRAINT chk_profit_share_rate CHECK (share_rate > 0 AND share_rate <= 1),
    CONSTRAINT chk_profit_share_amount CHECK (share_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分润明细 (4.56)';

-- --------------------------- 编号规则 (id=26/27) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(26, 1, 'PROFIT_SNAPSHOT', 'PFT', 'yyyyMMdd', 4, 'DAY', 0, '利润快照单号 (4.56)'),
(27, 1, 'COST_ITEM',       'CST', 'yyyyMMdd', 4, 'DAY', 0, '成本归集单号 (4.56)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 PROFIT_SNAPSHOT (3 条) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('PROFIT_SNAPSHOT', 0, 'PENDING', 'RUNNING',   'compute',  'role:finance_manager', '启动利润核算', 10, NOW(), NOW(), 0, 1),
('PROFIT_SNAPSHOT', 0, 'RUNNING', 'COMPLETED', 'complete', 'role:finance_manager', '核算完成并落分摊/分润明细', 20, NOW(), NOW(), 0, 1),
('PROFIT_SNAPSHOT', 0, 'RUNNING', 'FAILED',    'fail',     'role:finance_manager', '核算失败', 30, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (327..335 共 9 个) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(327, 1, NULL, 'profit:cost:list',         'API', '成本归集-列表', '/profit/cost-items', 1101, 1, 0, 0, NOW(), NOW()),
(328, 1, NULL, 'profit:cost:create',       'API', '成本归集-录入', '/profit/cost-items', 1102, 1, 0, 0, NOW(), NOW()),
(329, 1, NULL, 'profit:rule:list',         'API', '分润规则-列表', '/profit/share-rules', 1103, 1, 0, 0, NOW(), NOW()),
(330, 1, NULL, 'profit:rule:create',       'API', '分润规则-新建', '/profit/share-rules', 1104, 1, 0, 0, NOW(), NOW()),
(331, 1, NULL, 'profit:rule:disable',      'API', '分润规则-停用', '/profit/share-rules', 1105, 1, 0, 0, NOW(), NOW()),
(332, 1, NULL, 'profit:snapshot:list',     'API', '利润快照-列表', '/profit/snapshots', 1106, 1, 0, 0, NOW(), NOW()),
(333, 1, NULL, 'profit:snapshot:view',     'API', '利润快照-详情', '/profit/snapshots', 1107, 1, 0, 0, NOW(), NOW()),
(334, 1, NULL, 'profit:snapshot:create',   'API', '利润快照-创建', '/profit/snapshots', 1108, 1, 0, 0, NOW(), NOW()),
(335, 1, NULL, 'profit:snapshot:compute',  'API', '利润快照-核算', '/profit/snapshots', 1109, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (707..740 共 34 行) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 9
(707, 1, 1, 327, NOW()), (708, 1, 1, 328, NOW()), (709, 1, 1, 329, NOW()), (710, 1, 1, 330, NOW()),
(711, 1, 1, 331, NOW()), (712, 1, 1, 332, NOW()), (713, 1, 1, 333, NOW()), (714, 1, 1, 334, NOW()),
(715, 1, 1, 335, NOW()),
-- finance_manager (13): 9
(716, 1, 13, 327, NOW()), (717, 1, 13, 328, NOW()), (718, 1, 13, 329, NOW()), (719, 1, 13, 330, NOW()),
(720, 1, 13, 331, NOW()), (721, 1, 13, 332, NOW()), (722, 1, 13, 333, NOW()), (723, 1, 13, 334, NOW()),
(724, 1, 13, 335, NOW()),
-- finance_ops (11): 7（无 rule:create/disable）
(725, 1, 11, 327, NOW()), (726, 1, 11, 328, NOW()), (727, 1, 11, 329, NOW()), (728, 1, 11, 332, NOW()),
(729, 1, 11, 333, NOW()), (730, 1, 11, 334, NOW()), (731, 1, 11, 335, NOW()),
-- finance_reviewer (12): 4（只读）
(732, 1, 12, 327, NOW()), (733, 1, 12, 329, NOW()), (734, 1, 12, 332, NOW()), (735, 1, 12, 333, NOW()),
-- order_operator (16): 2（成本录入与查看）
(736, 1, 16, 327, NOW()), (737, 1, 16, 328, NOW()),
-- order_supervisor (17): 3（成本查看 + 快照只读）
(738, 1, 17, 327, NOW()), (739, 1, 17, 332, NOW()), (740, 1, 17, 333, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
