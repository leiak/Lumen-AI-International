-- ============================================================
-- 迭代 4.17 / 多式联运段 (Segment)
-- V1-V50 冻结；本迁移只新增 2 表 + SEGMENT 状态机 + 编号 + 权限种子
-- 号段盘点 (迁移前实测): sys_permission max=264, sys_role_permission max=537,
--   sys_number_rule max=9, t_state_transition max=228
-- ============================================================

CREATE TABLE IF NOT EXISTS t_order_segment (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    order_id            BIGINT          NOT NULL,
    segment_no          INT             NOT NULL DEFAULT 1,
    segment_no_label    VARCHAR(32)     DEFAULT NULL,
    segment_mode        VARCHAR(16)     NOT NULL,
    origin_id           BIGINT          DEFAULT NULL,
    dest_id             BIGINT          DEFAULT NULL,
    carrier_id          BIGINT          DEFAULT NULL,
    etd                 DATE            DEFAULT NULL,
    eta                 DATE            DEFAULT NULL,
    segment_status      VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    handover_event_id   BIGINT          DEFAULT NULL,
    request_id          VARCHAR(64)     DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_segment_order_no (tenant_id, order_id, segment_no, deleted),
    UNIQUE KEY uk_segment_request (tenant_id, request_id),
    KEY idx_segment_carrier (tenant_id, carrier_id),
    KEY idx_segment_status (tenant_id, segment_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='委托单段(多式联运)';

CREATE TABLE IF NOT EXISTS t_segment_handover (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    order_id            BIGINT          NOT NULL,
    from_segment_id     BIGINT          DEFAULT NULL,
    to_segment_id       BIGINT          DEFAULT NULL,
    handover_type       VARCHAR(20)     NOT NULL,
    event_time          DATETIME        DEFAULT NULL,
    location            VARCHAR(128)    DEFAULT NULL,
    quantity            DECIMAL(18,4)   DEFAULT NULL,
    doc_no              VARCHAR(64)     DEFAULT NULL,
    exception_flag      TINYINT         NOT NULL DEFAULT 0,
    responsibility_party VARCHAR(64)    DEFAULT NULL,
    request_id          VARCHAR(64)     DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_handover_request (tenant_id, request_id),
    KEY idx_handover_order (tenant_id, order_id),
    KEY idx_handover_segments (tenant_id, from_segment_id, to_segment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='多式联运段间交接事件';

-- --------------------------- 编号规则 ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (10, 1, 'SEG', 'SEG', 'yyyyMMdd', 6, 'DAY', 0, '多式联运段编号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed (10) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('SEGMENT','PENDING','PICKED','pick','role:order_operator','提货',10,0,NOW(),NOW(),0,1),
('SEGMENT','PENDING','CANCELLED','cancel','role:order_supervisor','取消',11,0,NOW(),NOW(),0,1),
('SEGMENT','PICKED','IN_TRANSIT','depart','role:order_operator','发运',20,0,NOW(),NOW(),0,1),
('SEGMENT','PICKED','EXCEPTION','exception','system','异常',21,0,NOW(),NOW(),0,1),
('SEGMENT','IN_TRANSIT','IN_TRANSIT','update','system','在途更新',30,0,NOW(),NOW(),0,1),
('SEGMENT','IN_TRANSIT','ARRIVED','arrive','system','到港/到达',31,0,NOW(),NOW(),0,1),
('SEGMENT','IN_TRANSIT','EXCEPTION','exception','system','异常',32,0,NOW(),NOW(),0,1),
('SEGMENT','ARRIVED','DELIVERED','deliver','system','交付',40,0,NOW(),NOW(),0,1),
('SEGMENT','ARRIVED','EXCEPTION','exception','system','异常',41,0,NOW(),NOW(),0,1),
('SEGMENT','EXCEPTION','IN_TRANSIT','resume','role:order_supervisor','恢复在途',50,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (6: 265..270) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(265,1,NULL,'segment:create','API','创建段','/segments',1601,1,0,0,NOW(),NOW()),
(266,1,NULL,'segment:view','API','查看段','/segments',1602,1,0,0,NOW(),NOW()),
(267,1,NULL,'segment:advance','API','推进段状态','/segments',1603,1,0,0,NOW(),NOW()),
(268,1,NULL,'segment:handover','API','段间交接','/segments',1604,1,0,0,NOW(),NOW()),
(269,1,NULL,'segment:cancel','API','取消段','/segments',1605,1,0,0,NOW(),NOW()),
(270,1,NULL,'customer:segment:view','API','门户查看段','/segments',1606,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (16: 538..553) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 6 条 265..270
(538,1,1,265,NOW()),(539,1,1,266,NOW()),(540,1,1,267,NOW()),
(541,1,1,268,NOW()),(542,1,1,269,NOW()),(543,1,1,270,NOW()),
-- order_operator (16): 4 条
(544,1,16,265,NOW()),(545,1,16,266,NOW()),(546,1,16,267,NOW()),(547,1,16,268,NOW()),
-- order_supervisor (17): 3 条
(548,1,17,266,NOW()),(549,1,17,268,NOW()),(550,1,17,269,NOW()),
-- customer_service (8): 1 条
(551,1,8,266,NOW()),
-- customer (14): 2 条
(552,1,14,270,NOW()),(553,1,14,266,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
