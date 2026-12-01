-- ============================================================
-- V46__quotation_schema.sql  (迭代 4.13 / 切片 D: 询价与报价)
--
-- 已有迁移 V1..V45 checksum 已冻结, 一律不改; 本轮所有新表/新列/新种子放这里。
-- 所有种子 INSERT 带 ON DUPLICATE KEY UPDATE, 重跑安全。
-- 幂等键约定: 业务单号唯一键与 converted_order_id 唯一键都【不带 deleted】
--             —— 单号一旦发出永久占用, 软删后不复用。
-- ============================================================

-- --------------------------- 1. 询价单 ---------------------------
CREATE TABLE IF NOT EXISTS t_inquiry (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    inquiry_no          VARCHAR(32)     NOT NULL COMMENT '询价单号 INQ-yyyyMMdd-6位流水',
    type                VARCHAR(32)     DEFAULT NULL COMMENT '询价类型/运输方式',
    customer_id         BIGINT          DEFAULT NULL COMMENT '匿名询价为 NULL',
    contact_name        VARCHAR(64)     DEFAULT NULL,
    contact_phone       VARCHAR(32)     DEFAULT NULL,
    source              VARCHAR(32)     DEFAULT NULL COMMENT 'PORTAL / ADMIN',
    origin_port         VARCHAR(64)     DEFAULT NULL,
    dest_port           VARCHAR(64)     DEFAULT NULL,
    trade_direction     VARCHAR(16)     DEFAULT NULL,
    incoterms           VARCHAR(16)     DEFAULT NULL,
    service_type        VARCHAR(16)     DEFAULT NULL,
    etd                 DATE            DEFAULT NULL,
    eta                 DATE            DEFAULT NULL,
    cargo_ready_date    DATE            DEFAULT NULL,
    transit_days        INT             DEFAULT NULL,
    total_qty           DECIMAL(18,3)   NOT NULL DEFAULT 0,
    total_weight_kg     DECIMAL(18,3)   NOT NULL DEFAULT 0,
    total_volume_cbm    DECIMAL(18,3)   NOT NULL DEFAULT 0,
    container_qty       INT             NOT NULL DEFAULT 0,
    container_type      VARCHAR(16)     DEFAULT NULL,
    insurance_flag      TINYINT         NOT NULL DEFAULT 0,
    customs_flag        TINYINT         NOT NULL DEFAULT 0,
    trucking_flag       TINYINT         NOT NULL DEFAULT 0,
    delivery_flag       TINYINT         NOT NULL DEFAULT 0,
    warehouse_flag      TINYINT         NOT NULL DEFAULT 0,
    packing_flag        TINYINT         NOT NULL DEFAULT 0,
    special_requirement VARCHAR(1000)   DEFAULT NULL,
    inquiry_status      VARCHAR(32)     NOT NULL DEFAULT 'PENDING_ASSIGN',
    assigned_sales_id   BIGINT          DEFAULT NULL,
    assigned_at         DATETIME        DEFAULT NULL,
    urgent_flag         TINYINT         NOT NULL DEFAULT 0,
    sla_due_at          DATETIME        DEFAULT NULL,
    responded_at        DATETIME        DEFAULT NULL,
    sla_status          VARCHAR(16)     DEFAULT NULL,
    accepted_quotation_id BIGINT        DEFAULT NULL,
    converted_order_id  BIGINT          DEFAULT NULL,
    remark              VARCHAR(1000)   DEFAULT NULL,
    created_by          BIGINT          DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by          BIGINT          DEFAULT NULL,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version             INT             NOT NULL DEFAULT 0,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_inquiry_no (tenant_id, inquiry_no),
    KEY idx_inquiry_tenant_status (tenant_id, inquiry_status),
    KEY idx_inquiry_customer (tenant_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='询价单';

-- --------------------------- 2. 询价货物 ---------------------------
CREATE TABLE IF NOT EXISTS t_inquiry_cargo (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    inquiry_id      BIGINT          NOT NULL,
    cargo_name_cn   VARCHAR(255)    NOT NULL,
    cargo_name_en   VARCHAR(255)    DEFAULT NULL,
    hs_code         VARCHAR(32)     DEFAULT NULL,
    pkg_type        VARCHAR(32)     DEFAULT NULL,
    qty             DECIMAL(18,3)   NOT NULL DEFAULT 0,
    unit            VARCHAR(16)     DEFAULT NULL,
    weight_kg       DECIMAL(18,3)   NOT NULL DEFAULT 0,
    volume_cbm      DECIMAL(18,3)   NOT NULL DEFAULT 0,
    length_cm       DECIMAL(12,2)   DEFAULT NULL,
    width_cm        DECIMAL(12,2)   DEFAULT NULL,
    height_cm       DECIMAL(12,2)   DEFAULT NULL,
    is_stackable    TINYINT         NOT NULL DEFAULT 0,
    cargo_value     DECIMAL(18,2)   DEFAULT NULL,
    currency_code   CHAR(3)         DEFAULT NULL,
    remark          VARCHAR(500)    DEFAULT NULL,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version         INT             NOT NULL DEFAULT 0,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_inquiry_cargo_inquiry (tenant_id, inquiry_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='询价货物明细';

-- --------------------------- 3. 报价单 ---------------------------
CREATE TABLE IF NOT EXISTS t_quotation (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    quotation_no        VARCHAR(32)     NOT NULL COMMENT '报价单号 QT-yyyyMMdd-6位流水',
    inquiry_id          BIGINT          DEFAULT NULL COMMENT '手工报价可空',
    customer_id         BIGINT          DEFAULT NULL,
    sales_id            BIGINT          DEFAULT NULL,
    title               VARCHAR(255)    DEFAULT NULL,
    quotation_version   INT             NOT NULL DEFAULT 1 COMMENT '同一询价下的报价版本',
    type                VARCHAR(32)     DEFAULT NULL,
    origin_port         VARCHAR(64)     DEFAULT NULL,
    dest_port           VARCHAR(64)     DEFAULT NULL,
    trade_direction     VARCHAR(16)     DEFAULT NULL,
    incoterms           VARCHAR(16)     DEFAULT NULL,
    service_type        VARCHAR(16)     DEFAULT NULL,
    etd                 DATE            DEFAULT NULL,
    eta                 DATE            DEFAULT NULL,
    routing             VARCHAR(255)    DEFAULT NULL,
    container_type      VARCHAR(16)     DEFAULT NULL,
    container_qty       INT             NOT NULL DEFAULT 0,
    subtotal_amount     DECIMAL(18,2)   NOT NULL DEFAULT 0,
    discount_amount     DECIMAL(18,2)   NOT NULL DEFAULT 0,
    total_amount        DECIMAL(18,2)   NOT NULL DEFAULT 0,
    cost_total          DECIMAL(18,2)   NOT NULL DEFAULT 0,
    gross_profit        DECIMAL(18,2)   NOT NULL DEFAULT 0,
    gross_margin_pct    DECIMAL(9,4)    NOT NULL DEFAULT 0,
    currency_code       CHAR(3)         NOT NULL DEFAULT 'CNY',
    valid_days          INT             NOT NULL DEFAULT 7,
    valid_until         DATETIME        DEFAULT NULL,
    locked_fx_rate      DECIMAL(12,6)   DEFAULT NULL,
    lock_rate_date      DATE            DEFAULT NULL,
    fx_from             CHAR(3)         DEFAULT NULL,
    fx_to               CHAR(3)         DEFAULT NULL,
    price_locked_at     DATETIME        DEFAULT NULL,
    rate_source         VARCHAR(32)     DEFAULT NULL,
    approval_status     VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    approved_by         BIGINT          DEFAULT NULL,
    approved_at         DATETIME        DEFAULT NULL,
    approval_reject_reason VARCHAR(255) DEFAULT NULL,
    quotation_status    VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    submitted_at        DATETIME        DEFAULT NULL,
    sent_at             DATETIME        DEFAULT NULL,
    viewed_at           DATETIME        DEFAULT NULL,
    accepted_at         DATETIME        DEFAULT NULL,
    rejected_at         DATETIME        DEFAULT NULL,
    expires_at          DATETIME        DEFAULT NULL,
    converted_at        DATETIME        DEFAULT NULL,
    converted_order_id  BIGINT          DEFAULT NULL COMMENT '转委托幂等键',
    created_by          BIGINT          DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by          BIGINT          DEFAULT NULL,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version             INT             NOT NULL DEFAULT 0,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_quotation_no (tenant_id, quotation_no),
    UNIQUE KEY uk_quotation_order (tenant_id, converted_order_id),
    KEY idx_quotation_tenant_status (tenant_id, quotation_status),
    KEY idx_quotation_customer (tenant_id, customer_id),
    KEY idx_quotation_inquiry (tenant_id, inquiry_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='报价单';

-- --------------------------- 4. 报价费用项 ---------------------------
CREATE TABLE IF NOT EXISTS t_quotation_item (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    quotation_id        BIGINT          NOT NULL,
    fee_type            VARCHAR(32)     NOT NULL,
    fee_name            VARCHAR(128)    NOT NULL,
    fee_category        VARCHAR(32)     DEFAULT NULL,
    calc_basis          VARCHAR(16)     NOT NULL,
    qty                 DECIMAL(18,3)   NOT NULL DEFAULT 0,
    unit_price          DECIMAL(18,4)   NOT NULL DEFAULT 0,
    amount              DECIMAL(18,2)   NOT NULL DEFAULT 0,
    currency_code       CHAR(3)         NOT NULL DEFAULT 'CNY',
    supplier_id         BIGINT          DEFAULT NULL,
    cost_unit_price     DECIMAL(18,4)   DEFAULT NULL,
    cost_amount         DECIMAL(18,2)   DEFAULT NULL,
    rate_source         VARCHAR(32)     DEFAULT NULL,
    is_mandatory        TINYINT         NOT NULL DEFAULT 0,
    is_tax_included     TINYINT         NOT NULL DEFAULT 0,
    remark              VARCHAR(500)    DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version             INT             NOT NULL DEFAULT 0,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_quotation_item_quotation (tenant_id, quotation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='报价费用项(发送后为不可变快照)';

-- --------------------------- 5. 运价库 ---------------------------
CREATE TABLE IF NOT EXISTS t_base_rate (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    rate_type           VARCHAR(32)     NOT NULL,
    carrier_id          BIGINT          DEFAULT NULL,
    origin_port         VARCHAR(64)     DEFAULT NULL,
    dest_port           VARCHAR(64)     DEFAULT NULL,
    container_type      VARCHAR(16)     DEFAULT NULL,
    min_weight_kg       DECIMAL(18,3)   DEFAULT NULL,
    max_weight_kg       DECIMAL(18,3)   DEFAULT NULL,
    min_volume_cbm      DECIMAL(18,3)   DEFAULT NULL,
    max_volume_cbm      DECIMAL(18,3)   DEFAULT NULL,
    base_price          DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code       CHAR(3)         NOT NULL DEFAULT 'CNY',
    valid_from          DATE            DEFAULT NULL,
    valid_to            DATE            DEFAULT NULL,
    contract_no         VARCHAR(64)     DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version             INT             NOT NULL DEFAULT 0,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_base_rate_match (tenant_id, rate_type, origin_port, dest_port)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='基础运价库';

-- --------------------------- 6. 附加费库 ---------------------------
CREATE TABLE IF NOT EXISTS t_surcharge (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    surcharge_code      VARCHAR(32)     NOT NULL,
    name                VARCHAR(128)    NOT NULL,
    carrier_id          BIGINT          DEFAULT NULL,
    port_id             VARCHAR(64)     DEFAULT NULL,
    route_from          VARCHAR(64)     DEFAULT NULL,
    route_to            VARCHAR(64)     DEFAULT NULL,
    calc_type           VARCHAR(16)     NOT NULL COMMENT 'FIXED/PERCENT/PER_CONTAINER/PER_TICKET',
    amount              DECIMAL(18,4)   NOT NULL DEFAULT 0,
    currency_code       CHAR(3)         NOT NULL DEFAULT 'CNY',
    valid_from          DATE            DEFAULT NULL,
    valid_to            DATE            DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version             INT             NOT NULL DEFAULT 0,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_surcharge_match (tenant_id, surcharge_code, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='附加费库';

-- --------------------------- 7. 委托单来源列 ---------------------------
-- 新迁移里 ALTER 既有表是允许的; 冻结的 V42 本身不许改。
ALTER TABLE t_order
    ADD COLUMN source_type VARCHAR(32) NULL COMMENT '来源类型: QUOTATION / MANUAL',
    ADD COLUMN source_id   BIGINT      NULL COMMENT '来源单据 id (报价单 id)';

-- --------------------------- 8. 编号规则 ---------------------------
-- V4 的 ORDER 行 id=1 / tenant_id=1, 本轮取 id=2,3; 唯一键 (tenant_id, code)。
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (2, 1, 'INQ', 'INQ', 'yyyyMMdd', 6, 'DAY', 0, '询价单号'),
       (3, 1, 'QT',  'QT',  'yyyyMMdd', 6, 'DAY', 0, '报价单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 9. 状态机 seed ---------------------------
-- 合法性以库表为准; Java 侧不维护第二份可写状态表。
-- t_state_transition 唯一键 (state_machine_code, from_state, to_state, tenant_id),
-- 不指定 id (自增), 重复执行撞唯一键后只更新说明。
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('INQUIRY','PENDING_ASSIGN','ASSIGNED','assign','role:order_supervisor','分配销售并启动 SLA',10,0,NOW(),NOW(),0,1),
('INQUIRY','PENDING_ASSIGN','WITHDRAWN','withdraw','role:customer','客户撤回',11,0,NOW(),NOW(),0,1),
('INQUIRY','ASSIGNED','QUOTING','accept','role:order_sales','销售接受询价',20,0,NOW(),NOW(),0,1),
('INQUIRY','ASSIGNED','PENDING_ASSIGN','forward','role:order_supervisor','主管转派',21,0,NOW(),NOW(),0,1),
('INQUIRY','QUOTING','QUOTED','quote','role:order_sales','报价完整',30,0,NOW(),NOW(),0,1),
('INQUIRY','QUOTED','ACCEPTED','accept_quotation','role:customer','客户采纳报价',40,0,NOW(),NOW(),0,1),
('INQUIRY','QUOTED','REJECTED','reject','role:customer','客户拒绝报价',41,0,NOW(),NOW(),0,1),
('INQUIRY','QUOTING','EXPIRED','expire','system','询价响应超时',50,0,NOW(),NOW(),0,1),
('INQUIRY','QUOTED','EXPIRED','expire','system','询价超有效期',51,0,NOW(),NOW(),0,1),
('INQUIRY','ACCEPTED','CLOSED','close','role:order_sales','归档',60,0,NOW(),NOW(),0,1),
('INQUIRY','REJECTED','CLOSED','close','role:order_sales','归档',61,0,NOW(),NOW(),0,1),
('INQUIRY','EXPIRED','CLOSED','close','system','归档',62,0,NOW(),NOW(),0,1),
('INQUIRY','WITHDRAWN','CLOSED','close','role:order_sales','归档',63,0,NOW(),NOW(),0,1),
('QUOTATION','DRAFT','PENDING_APPROVAL','submit','role:order_sales','提交审批',10,0,NOW(),NOW(),0,1),
('QUOTATION','PENDING_APPROVAL','APPROVAL_REJECTED','reject','role:order_supervisor','主管驳回',20,0,NOW(),NOW(),0,1),
('QUOTATION','APPROVAL_REJECTED','PENDING_APPROVAL','resubmit','role:order_sales','修正后重提',21,0,NOW(),NOW(),0,1),
('QUOTATION','PENDING_APPROVAL','APPROVED','approve','role:order_supervisor','主管通过',22,0,NOW(),NOW(),0,1),
('QUOTATION','APPROVED','SENT','send','role:order_sales','锁价锁汇率并发送',30,0,NOW(),NOW(),0,1),
('QUOTATION','SENT','VIEWED','view','role:customer','客户已读',40,0,NOW(),NOW(),0,1),
('QUOTATION','SENT','ACCEPTED','accept','role:customer','客户采纳',41,0,NOW(),NOW(),0,1),
('QUOTATION','VIEWED','ACCEPTED','accept','role:customer','客户采纳',42,0,NOW(),NOW(),0,1),
('QUOTATION','SENT','REJECTED','reject','role:customer','客户拒绝',43,0,NOW(),NOW(),0,1),
('QUOTATION','VIEWED','REJECTED','reject','role:customer','客户拒绝',44,0,NOW(),NOW(),0,1),
('QUOTATION','SENT','EXPIRED','expire','system','超过有效期',45,0,NOW(),NOW(),0,1),
('QUOTATION','VIEWED','EXPIRED','expire','system','超过有效期',46,0,NOW(),NOW(),0,1),
('QUOTATION','SENT','WITHDRAWN','withdraw','role:order_sales','销售撤回',47,0,NOW(),NOW(),0,1),
('QUOTATION','VIEWED','WITHDRAWN','withdraw','role:order_sales','销售撤回',48,0,NOW(),NOW(),0,1),
('QUOTATION','ACCEPTED','CLOSED','close','role:order_sales','归档',60,0,NOW(),NOW(),0,1),
('QUOTATION','REJECTED','CLOSED','close','role:order_sales','归档',61,0,NOW(),NOW(),0,1),
('QUOTATION','EXPIRED','CLOSED','close','system','归档',62,0,NOW(),NOW(),0,1),
('QUOTATION','WITHDRAWN','CLOSED','close','role:order_sales','归档',63,0,NOW(),NOW(),0,1),
('QUOTATION','DRAFT','VOIDED','void','role:order_sales','草稿作废',70,0,NOW(),NOW(),0,1),
('QUOTATION','PENDING_APPROVAL','VOIDED','void','role:order_supervisor','审批中作废',71,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name),
    guard_expression = VALUES(guard_expression),
    description = VALUES(description),
    sort_order = VALUES(sort_order);

-- --------------------------- 10. 权限 seed ---------------------------
-- id 盘点: sys_permission 当前最大 186 (V43); sys_role_permission 当前最大 361 (V43);
--         角色: 1=SUPER_ADMIN, 14=customer, 15=order_sales, 17=order_supervisor。
-- 每批新权限都必须显式绑 SUPER_ADMIN —— V2 只绑了 1..27, 不存在自动继承。
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(187,1,NULL,'inquiry:create','API','创建询价','/inquiry',1201,1,0,0,NOW(),NOW()),
(188,1,NULL,'inquiry:view','API','查看询价','/inquiry',1202,1,0,0,NOW(),NOW()),
(189,1,NULL,'inquiry:assign','API','分配询价','/inquiry',1203,1,0,0,NOW(),NOW()),
(190,1,NULL,'inquiry:accept','API','接受询价','/inquiry',1204,1,0,0,NOW(),NOW()),
(191,1,NULL,'inquiry:forward','API','转派询价','/inquiry',1205,1,0,0,NOW(),NOW()),
(192,1,NULL,'inquiry:withdraw','API','撤回询价','/inquiry',1206,1,0,0,NOW(),NOW()),
(193,1,NULL,'inquiry:compute','API','试算报价','/inquiry',1207,1,0,0,NOW(),NOW()),
(194,1,NULL,'quotation:create','API','创建报价','/quotation',1211,1,0,0,NOW(),NOW()),
(195,1,NULL,'quotation:view','API','查看报价','/quotation',1212,1,0,0,NOW(),NOW()),
(196,1,NULL,'quotation:submit','API','提交报价','/quotation',1213,1,0,0,NOW(),NOW()),
(197,1,NULL,'quotation:approve','API','审批通过报价','/quotation',1214,1,0,0,NOW(),NOW()),
(198,1,NULL,'quotation:reject','API','驳回报价','/quotation',1215,1,0,0,NOW(),NOW()),
(199,1,NULL,'quotation:send','API','发送报价(锁价)','/quotation',1216,1,0,0,NOW(),NOW()),
(200,1,NULL,'quotation:withdraw','API','撤回报价','/quotation',1217,1,0,0,NOW(),NOW()),
(201,1,NULL,'customer:inquiry:create','API','客户自助询价','/portal/inquiry',1218,1,0,0,NOW(),NOW()),
(202,1,NULL,'customer:inquiry:view','API','客户查看询价','/portal/inquiry',1219,1,0,0,NOW(),NOW()),
(203,1,NULL,'customer:quotation:view','API','客户查看报价','/portal/quotation',1220,1,0,0,NOW(),NOW()),
(204,1,NULL,'customer:quotation:accept','API','客户采纳报价','/portal/quotation',1221,1,0,0,NOW(),NOW()),
(205,1,NULL,'customer:quotation:reject','API','客户拒绝报价','/portal/quotation',1222,1,0,0,NOW(),NOW()),
(206,1,NULL,'customer:quotation:mark-view','API','客户标记已读','/portal/quotation',1223,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

INSERT INTO sys_role_permission (id, role_id, permission_id, tenant_id, created_at)
VALUES
-- SUPER_ADMIN: 全量 20 条
(362,1,187,1,NOW()),(363,1,188,1,NOW()),(364,1,189,1,NOW()),(365,1,190,1,NOW()),
(366,1,191,1,NOW()),(367,1,192,1,NOW()),(368,1,193,1,NOW()),(369,1,194,1,NOW()),
(370,1,195,1,NOW()),(371,1,196,1,NOW()),(372,1,197,1,NOW()),(373,1,198,1,NOW()),
(374,1,199,1,NOW()),(375,1,200,1,NOW()),(376,1,201,1,NOW()),(377,1,202,1,NOW()),
(378,1,203,1,NOW()),(379,1,204,1,NOW()),(380,1,205,1,NOW()),(381,1,206,1,NOW()),
-- order_sales
(382,15,187,1,NOW()),(383,15,188,1,NOW()),(384,15,190,1,NOW()),(385,15,191,1,NOW()),
(386,15,192,1,NOW()),(387,15,193,1,NOW()),(388,15,194,1,NOW()),(389,15,195,1,NOW()),
(390,15,196,1,NOW()),(391,15,199,1,NOW()),(392,15,200,1,NOW()),
-- order_supervisor
(393,17,188,1,NOW()),(394,17,189,1,NOW()),(395,17,195,1,NOW()),(396,17,197,1,NOW()),
(397,17,198,1,NOW()),
-- customer
(398,14,201,1,NOW()),(399,14,202,1,NOW()),(400,14,203,1,NOW()),
(401,14,204,1,NOW()),(402,14,205,1,NOW()),(403,14,206,1,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
