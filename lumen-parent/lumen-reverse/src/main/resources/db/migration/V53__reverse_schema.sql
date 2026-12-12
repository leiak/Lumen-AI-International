-- ============================================================
-- 迭代 4.19: 逆向物流域 (Reverse Logistics)
-- 号段盘点 (迁移前实测): sys_permission max=276, sys_role_permission max=570,
--   sys_number_rule max=12
-- V1-V52 冻结, 本迁移只新增对象
-- ============================================================

CREATE TABLE IF NOT EXISTS t_return_request (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    return_no       VARCHAR(32)     NOT NULL,
    request_id      VARCHAR(64)     NOT NULL,
    customer_id     BIGINT          NOT NULL,
    order_id        BIGINT          DEFAULT NULL,
    return_type     VARCHAR(20)     NOT NULL,
    reason          VARCHAR(255)    DEFAULT NULL,
    reason_code     VARCHAR(32)     DEFAULT NULL,
    return_qty      DECIMAL(18,4)   DEFAULT NULL,
    received_value  DECIMAL(18,4)   DEFAULT NULL,
    request_status  VARCHAR(24)     NOT NULL DEFAULT 'DRAFT',
    approver_id     BIGINT          DEFAULT NULL,
    decision_at     DATETIME        DEFAULT NULL,
    decision_reason VARCHAR(255)    DEFAULT NULL,
    return_order_id BIGINT          DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_request_no (tenant_id, return_no),
    UNIQUE KEY uk_request_req (tenant_id, request_id),
    KEY idx_request_customer (tenant_id, customer_id, request_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='退货申请';

CREATE TABLE IF NOT EXISTS t_return_order (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    return_order_no     VARCHAR(32)     NOT NULL,
    request_ref         BIGINT          DEFAULT NULL,
    origin_type         VARCHAR(20)     NOT NULL,
    from_warehouse_id   BIGINT          DEFAULT NULL,
    to_warehouse_id     BIGINT          DEFAULT NULL,
    carrier_id          BIGINT          DEFAULT NULL,
    return_order_status VARCHAR(24)     NOT NULL DEFAULT 'PENDING_RECEIVE',
    return_freight      DECIMAL(18,4)   DEFAULT NULL,
    refund_amount       DECIMAL(18,4)   DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_order_no (tenant_id, return_order_no),
    KEY idx_order_request (tenant_id, request_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='逆向物流单';

CREATE TABLE IF NOT EXISTS t_return_order_item (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    return_order_id BIGINT          NOT NULL,
    sku             VARCHAR(64)     NOT NULL,
    qty             DECIMAL(18,4)   NOT NULL,
    batch_no        VARCHAR(64)     DEFAULT NULL,
    disposition     VARCHAR(20)     DEFAULT NULL,
    processed_qty   DECIMAL(18,4)   DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_item_order (tenant_id, return_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='逆向明细';

CREATE TABLE IF NOT EXISTS t_return_inspection (
    id              BIGINT          NOT NULL,
    tenant_id       BIGINT          NOT NULL DEFAULT 1,
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    version         INT             NOT NULL DEFAULT 0,
    return_order_id BIGINT          NOT NULL,
    inspected_by    BIGINT          DEFAULT NULL,
    result          VARCHAR(20)     NOT NULL,
    disposition     VARCHAR(255)    DEFAULT NULL,
    remark          TEXT            DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_insp_order (tenant_id, return_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='质检处置';

-- --------------------------- 编号规则 (id=13) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(13, 1, 'RTN', 'RTN', 'yyyyMMdd', 6, 'DAY', 0, '退货申请单号/逆向单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed: RETURN_REQUEST 10 + RETURN_ORDER 6 ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('RETURN_REQUEST','DRAFT','PENDING_APPROVAL','submit','role:customer','提交审批',10,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','PENDING_APPROVAL','APPROVED','approve','role:approver','审批通过',20,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','PENDING_APPROVAL','REJECTED','reject','role:approver','驳回',21,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','APPROVED','EXECUTING','dispatch','system','下发返回指令',30,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','EXECUTING','RECEIVED','receive','role:warehouse','收货验收',40,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','RECEIVED','INSPECTING','inspect','role:inspector','质检开始',50,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','INSPECTING','PROCESSED','process','role:inspector','处置完成',60,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','PROCESSED','REFUNDED','refund','role:finance','退费核销',70,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','REFUNDED','CLOSED','close','system','归档关单',80,0,NOW(),NOW(),0,1),
('RETURN_REQUEST','REJECTED','CLOSED','close','system','驳回关单',81,0,NOW(),NOW(),0,1),
('RETURN_ORDER','PENDING_RECEIVE','RECEIVED','receive','role:warehouse','收货',10,0,NOW(),NOW(),0,1),
('RETURN_ORDER','RECEIVED','INSPECTING','inspect','role:inspector','质检',20,0,NOW(),NOW(),0,1),
('RETURN_ORDER','INSPECTING','RESTOCKED','restock','system','退库',30,0,NOW(),NOW(),0,1),
('RETURN_ORDER','INSPECTING','REPAIRED','repair','system','维修翻新',31,0,NOW(),NOW(),0,1),
('RETURN_ORDER','INSPECTING','SCRAPPED','scrap','role:approver','报废',32,0,NOW(),NOW(),0,1),
('RETURN_ORDER','RESTOCKED','CLOSED','close','system','关单',40,0,NOW(),NOW(),0,1),
('RETURN_ORDER','REPAIRED','CLOSED','close','system','关单',41,0,NOW(),NOW(),0,1),
('RETURN_ORDER','SCRAPPED','CLOSED','close','system','关单',42,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (6: 277..282) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(277,1,NULL,'reverse:request','API','创建退货申请','/reverse',1801,1,0,0,NOW(),NOW()),
(278,1,NULL,'reverse:approve','API','退货审批','/reverse',1802,1,0,0,NOW(),NOW()),
(279,1,NULL,'reverse:view','API','查看退货单','/reverse',1803,1,0,0,NOW(),NOW()),
(280,1,NULL,'reverse:dispose','API','质检处置与退费','/reverse',1804,1,0,0,NOW(),NOW()),
(281,1,NULL,'reverse:receive','API','逆向收货','/reverse',1805,1,0,0,NOW(),NOW()),
(282,1,NULL,'customer:reverse:view','API','门户查看退货单','/reverse',1806,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (571..) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 6 条
(571,1,1,277,NOW()),(572,1,1,278,NOW()),(573,1,1,279,NOW()),
(574,1,1,280,NOW()),(575,1,1,281,NOW()),(576,1,1,282,NOW()),
-- customer_service (8): 4 条
(577,1,8,277,NOW()),(578,1,8,279,NOW()),(579,1,8,281,NOW()),(580,1,8,282,NOW()),
-- finance_manager (10 role?) / order_supervisor (17): 审批+处置
(581,1,17,278,NOW()),(582,1,17,280,NOW()),(583,1,17,279,NOW()),
-- customer (14): 门户查看 + 创建
(584,1,14,282,NOW()),(585,1,14,277,NOW()),(586,1,14,279,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
