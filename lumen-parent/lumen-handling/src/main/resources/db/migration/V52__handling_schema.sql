-- ============================================================
-- 迭代 4.18 / 装卸与换装转运 (Handling & Transshipment)
-- V1-V51 冻结；本迁移只新增 4 表 + TS/HD 状态机 + 编号 + 权限种子
-- 号段盘点 (迁移前实测): sys_permission max=270, sys_role_permission max=553,
--   sys_number_rule max=10
-- ============================================================

CREATE TABLE IF NOT EXISTS t_transshipment_task (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    task_no             VARCHAR(32)     NOT NULL,
    order_id            BIGINT          NOT NULL,
    from_segment_id     BIGINT          DEFAULT NULL,
    to_segment_id       BIGINT          DEFAULT NULL,
    transit_hub_id      BIGINT          DEFAULT NULL,
    ts_mode             VARCHAR(16)     NOT NULL,
    ts_status           VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    resource_id         BIGINT          DEFAULT NULL,
    planned_at          DATETIME        DEFAULT NULL,
    actual_at           DATETIME        DEFAULT NULL,
    request_id          VARCHAR(64)     DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_no (tenant_id, task_no),
    UNIQUE KEY uk_task_request (tenant_id, request_id),
    KEY idx_task_order (tenant_id, order_id, ts_status),
    KEY idx_task_hub (tenant_id, transit_hub_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='转运任务';

CREATE TABLE IF NOT EXISTS t_handling_order (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    handling_no         VARCHAR(32)     NOT NULL,
    transshipment_task_id BIGINT        NOT NULL,
    work_type           VARCHAR(16)     NOT NULL,
    resource_id         BIGINT          DEFAULT NULL,
    handler_id          BIGINT          DEFAULT NULL,
    hd_status           VARCHAR(20)     NOT NULL DEFAULT 'SCHEDULED',
    started_at          DATETIME        DEFAULT NULL,
    completed_at        DATETIME        DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_handling_no (tenant_id, handling_no),
    KEY idx_handling_task (tenant_id, transshipment_task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='装卸作业单';

CREATE TABLE IF NOT EXISTS t_handling_resource (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    resource_no         VARCHAR(32)     NOT NULL,
    resource_type       VARCHAR(16)     NOT NULL,
    capacity            DECIMAL(18,4)   DEFAULT NULL,
    transit_hub_id      BIGINT          DEFAULT NULL,
    res_status          VARCHAR(16)     NOT NULL DEFAULT 'IDLE',
    occupied_by         VARCHAR(64)     DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_resource_no (tenant_id, resource_no),
    KEY idx_resource_hub (tenant_id, transit_hub_id, res_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='装卸资源';

CREATE TABLE IF NOT EXISTS t_transit_hub (
    id                  BIGINT          NOT NULL,
    tenant_id           BIGINT          NOT NULL DEFAULT 1,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    hub_no              VARCHAR(32)     NOT NULL,
    hub_name            VARCHAR(128)    NOT NULL,
    hub_type            VARCHAR(20)     NOT NULL,
    country             VARCHAR(16)     DEFAULT NULL,
    region              VARCHAR(64)     DEFAULT NULL,
    address             VARCHAR(255)    DEFAULT NULL,
    capacity            DECIMAL(18,4)   DEFAULT NULL,
    hub_status          VARCHAR(16)     NOT NULL DEFAULT 'NORMAL',
    PRIMARY KEY (id),
    UNIQUE KEY uk_hub_no (tenant_id, hub_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='中转节点';

-- --------------------------- 编号规则 ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(11, 1, 'TSK', 'TSK', 'yyyyMMdd', 6, 'DAY', 0, '转运任务号'),
(12, 1, 'HDL', 'HDL', 'yyyyMMdd', 6, 'DAY', 0, '装卸作业单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed (TS 7 + HD 3) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('TS','PENDING','ARRIVED','arrive','role:order_operator','货物到位',10,0,NOW(),NOW(),0,1),
('TS','ARRIVED','LOADING','load','role:order_operator','启动装卸',20,0,NOW(),NOW(),0,1),
('TS','LOADING','TRANSFERRED','transfer','system','换装完成',30,0,NOW(),NOW(),0,1),
('TS','TRANSFERRED','DEPARTED','depart','system','离场',40,0,NOW(),NOW(),0,1),
('TS','PENDING','EXCEPTION','exception','system','异常',51,0,NOW(),NOW(),0,1),
('TS','ARRIVED','EXCEPTION','exception','system','异常',52,0,NOW(),NOW(),0,1),
('TS','LOADING','EXCEPTION','exception','system','异常',53,0,NOW(),NOW(),0,1),
('HD','SCHEDULED','LOADING','start','role:order_operator','派工',10,0,NOW(),NOW(),0,1),
('HD','LOADING','COMPLETED','complete','system','作业完成',20,0,NOW(),NOW(),0,1),
('HD','LOADING','EXCEPTION','exc','system','上报异常',30,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (6: 271..276) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(271,1,NULL,'handling:create','API','创建转运任务','/handling',1701,1,0,0,NOW(),NOW()),
(272,1,NULL,'handling:view','API','查看转运任务','/handling',1702,1,0,0,NOW(),NOW()),
(273,1,NULL,'handling:advance','API','推进转运任务','/handling',1703,1,0,0,NOW(),NOW()),
(274,1,NULL,'handling:resource','API','装卸资源调度','/handling/resources',1704,1,0,0,NOW(),NOW()),
(275,1,NULL,'handling:order','API','装卸作业派工','/handling/orders',1705,1,0,0,NOW(),NOW()),
(276,1,NULL,'customer:handling:view','API','门户查看转运任务','/handling',1706,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (17: 554..570) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 6 条
(554,1,1,271,NOW()),(555,1,1,272,NOW()),(556,1,1,273,NOW()),
(557,1,1,274,NOW()),(558,1,1,275,NOW()),(559,1,1,276,NOW()),
-- order_operator (16): 4 条
(560,1,16,271,NOW()),(561,1,16,272,NOW()),(562,1,16,273,NOW()),(563,1,16,275,NOW()),
-- order_supervisor (17): 2 条
(564,1,17,272,NOW()),(565,1,17,274,NOW()),
-- customer_service (8): 2 条
(566,1,8,272,NOW()),(567,1,8,273,NOW()),
-- customer (14): 3 条
(568,1,14,276,NOW()),(569,1,14,272,NOW()),(570,1,14,271,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);

-- --------------------------- 中转节点样例 ---------------------------
INSERT INTO t_transit_hub (id, tenant_id, hub_no, hub_name, hub_type, country, region, capacity, hub_status, version)
VALUES
(1,1,'HUB-YARD-01','一号堆场','YARD','CN','ASIA',500.0000,'NORMAL',0),
(2,1,'HUB-DOCK-01','一号月台','DOCK','CN','ASIA',50.0000,'NORMAL',0)
ON DUPLICATE KEY UPDATE hub_name = VALUES(hub_name);

-- --------------------------- 装卸资源样例 ---------------------------
INSERT INTO t_handling_resource (id, tenant_id, resource_no, resource_type, capacity, transit_hub_id, res_status, version)
VALUES
(1,1,'RES-DOCK-1','DOCK',50.0000,2,'IDLE',0),
(2,1,'RES-FORK-1','EQUIPMENT',10.0000,1,'IDLE',0)
ON DUPLICATE KEY UPDATE resource_type = VALUES(resource_type);
