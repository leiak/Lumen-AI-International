-- ============================================================
-- 迭代 4.15 / F 切片：跟踪与异常
-- V1-V48 冻结；本迁移只新增 4 表 + 3 套状态机 + 编号 + 权限种子
-- ============================================================

CREATE TABLE IF NOT EXISTS t_tracking_event (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    event_no               VARCHAR(32)     NOT NULL COMMENT 'TRK 事件号',
    source_type            VARCHAR(16)     NOT NULL COMMENT 'MANUAL/EDI/API/GPS/MAIL',
    source_event_id        VARCHAR(64)     DEFAULT NULL COMMENT '来源事件号',
    request_id             VARCHAR(64)     NOT NULL COMMENT '入站幂等键',
    order_id               BIGINT          DEFAULT NULL,
    booking_id             BIGINT          DEFAULT NULL,
    container_no           VARCHAR(32)     DEFAULT NULL,
    business_key           VARCHAR(128)    NOT NULL COMMENT '同业务同事件合并键',
    raw_type               VARCHAR(64)     NOT NULL COMMENT '原始事件类型',
    event_type             VARCHAR(64)     DEFAULT NULL COMMENT '归一化后标准事件',
    event_time             DATETIME        NOT NULL COMMENT '事件发生时间',
    description            VARCHAR(500)    DEFAULT NULL,
    payload_json           TEXT            DEFAULT NULL,
    pipeline_status        VARCHAR(20)     NOT NULL DEFAULT 'RAW'
        COMMENT 'RAW/NORMALIZED/PUBLISHED/DISCARDED/ANOMALOUS',
    normalized_at          DATETIME        DEFAULT NULL,
    published_at           DATETIME        DEFAULT NULL,
    discarded_reason       VARCHAR(200)    DEFAULT NULL,
    mile_code              VARCHAR(16)     DEFAULT NULL,
    milestone_instance_id  BIGINT          DEFAULT NULL,
    exception_event_id     BIGINT          DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tracking_request (tenant_id, request_id),
    KEY idx_tracking_business (tenant_id, business_key, event_time),
    KEY idx_tracking_order (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='跟踪事件（EP-5 归一化管道）';

CREATE TABLE IF NOT EXISTS t_exception_event (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    exception_no           VARCHAR(32)     NOT NULL COMMENT 'EXC 异常单号',
    order_id               BIGINT          DEFAULT NULL,
    tracking_event_id      BIGINT          DEFAULT NULL,
    source_type            VARCHAR(16)     DEFAULT NULL,
    source_ref             VARCHAR(64)     DEFAULT NULL,
    exception_type         VARCHAR(32)     NOT NULL,
    severity               VARCHAR(10)     NOT NULL COMMENT 'HIGH/MEDIUM/LOW',
    description            TEXT            DEFAULT NULL,
    responsible_party      VARCHAR(20)     DEFAULT NULL,
    root_cause             TEXT            DEFAULT NULL,
    solution               TEXT            DEFAULT NULL,
    customer_notified      TINYINT         NOT NULL DEFAULT 0,
    status                 VARCHAR(20)     NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/PROCESSING/ESCALATED/TICKETED/RESOLVED/CLOSED/REOPENED',
    assignee               BIGINT          DEFAULT NULL,
    escalated_level        INT             NOT NULL DEFAULT 0,
    sla_first_response_at  DATETIME        DEFAULT NULL,
    sla_resolve_at         DATETIME        DEFAULT NULL,
    first_responded_at     DATETIME        DEFAULT NULL,
    resolved_at            DATETIME        DEFAULT NULL,
    reopened_at            DATETIME        DEFAULT NULL,
    closed_at              DATETIME        DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_exception_no (tenant_id, exception_no),
    KEY idx_exception_order (tenant_id, order_id, status),
    KEY idx_exception_sla (tenant_id, status, sla_first_response_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='异常事件与 SLA';

CREATE TABLE IF NOT EXISTS t_eta (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    related_biz_type       VARCHAR(20)     NOT NULL COMMENT 'ORDER/BOOKING/CONTAINER',
    related_biz_id         BIGINT          NOT NULL,
    target_event           VARCHAR(20)     NOT NULL COMMENT 'ARRIVAL/DELIVERY/SIGNED',
    predicted_at           DATETIME        NOT NULL,
    previous_predicted_at  DATETIME        DEFAULT NULL,
    confidence             DECIMAL(5,4)    DEFAULT NULL,
    source_model           VARCHAR(64)     DEFAULT NULL,
    status                 VARCHAR(16)     NOT NULL DEFAULT 'INITIAL'
        COMMENT 'INITIAL/GENERATED/REFRESHED/STALE/CONFIRMED',
    stale_at               DATETIME        DEFAULT NULL,
    confirmed_at           DATETIME        DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_eta_target (tenant_id, related_biz_type, related_biz_id, target_event),
    KEY idx_eta_status (tenant_id, status, predicted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='ETA 预测';

CREATE TABLE IF NOT EXISTS t_milestone_instance (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    order_id               BIGINT          NOT NULL,
    mile_code              VARCHAR(16)     NOT NULL COMMENT 'M-01..M-12',
    reached_at             DATETIME        DEFAULT NULL,
    source_event_id        BIGINT          DEFAULT NULL,
    sla_planned_at         DATETIME        DEFAULT NULL,
    status                 VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/REACHED/OVERDUE',
    PRIMARY KEY (id),
    UNIQUE KEY uk_milestone (tenant_id, order_id, mile_code),
    KEY idx_milestone_order (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='里程碑实例';

-- --------------------------- 编号规则 ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (7, 1, 'TRK', 'TRK', 'yyyyMMdd', 6, 'DAY', 0, '跟踪事件号'),
       (8, 1, 'EXC', 'EXC', 'yyyyMMdd', 6, 'DAY', 0, '异常单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
-- TRACKING (4)
('TRACKING','RAW','NORMALIZED','normalize','system','清洗转码合并',10,0,NOW(),NOW(),0,1),
('TRACKING','NORMALIZED','PUBLISHED','publish','system','发布到时间线',20,0,NOW(),NOW(),0,1),
('TRACKING','NORMALIZED','DISCARDED','discard','system','重复或不可信丢弃',21,0,NOW(),NOW(),0,1),
('TRACKING','PUBLISHED','ANOMALOUS','anomaly','system','命中异常规则',30,0,NOW(),NOW(),0,1),
-- ETA (7)
('ETA','INITIAL','GENERATED','generate','system','首次预测',10,0,NOW(),NOW(),0,1),
('ETA','GENERATED','REFRESHED','refresh','system','变化超阈值刷新',20,0,NOW(),NOW(),0,1),
('ETA','REFRESHED','REFRESHED','refresh','system','连续刷新',21,0,NOW(),NOW(),0,1),
('ETA','GENERATED','STALE','stale','system','数据稀疏失效',30,0,NOW(),NOW(),0,1),
('ETA','REFRESHED','STALE','stale','system','数据稀疏失效',31,0,NOW(),NOW(),0,1),
('ETA','GENERATED','CONFIRMED','confirm','system','里程碑佐实',40,0,NOW(),NOW(),0,1),
('ETA','REFRESHED','CONFIRMED','confirm','system','里程碑佐实',41,0,NOW(),NOW(),0,1),
-- EXCEPTION (9)
('EXCEPTION','PENDING','PROCESSING','assign','role:customer_service','受理分派',10,0,NOW(),NOW(),0,1),
('EXCEPTION','PROCESSING','ESCALATED','escalate','system','超时升级',20,0,NOW(),NOW(),0,1),
('EXCEPTION','ESCALATED','ESCALATED','escalate','system','继续升级',21,0,NOW(),NOW(),0,1),
('EXCEPTION','PROCESSING','TICKETED','ticket','role:customer_service','转工单',30,0,NOW(),NOW(),0,1),
('EXCEPTION','ESCALATED','TICKETED','ticket','role:customer_service','转工单',31,0,NOW(),NOW(),0,1),
('EXCEPTION','PROCESSING','RESOLVED','resolve','role:customer_service','处置完成',40,0,NOW(),NOW(),0,1),
('EXCEPTION','ESCALATED','RESOLVED','resolve','role:customer_service','处置完成',41,0,NOW(),NOW(),0,1),
('EXCEPTION','RESOLVED','CLOSED','close','role:customer_service','确认归档',50,0,NOW(),NOW(),0,1),
('EXCEPTION','CLOSED','REOPENED','reopen','role:cs_supervisor','客户异议重开',60,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (14: 239..252) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(239,1,NULL,'tracking:ingest','API','入站跟踪事件','/tracking',1401,1,0,0,NOW(),NOW()),
(240,1,NULL,'tracking:view','API','查看跟踪事件','/tracking',1402,1,0,0,NOW(),NOW()),
(241,1,NULL,'tracking:normalize','API','归一化处理','/tracking',1403,1,0,0,NOW(),NOW()),
(242,1,NULL,'milestone:view','API','查看里程碑','/milestone',1411,1,0,0,NOW(),NOW()),
(243,1,NULL,'eta:view','API','查看 ETA','/eta',1421,1,0,0,NOW(),NOW()),
(244,1,NULL,'eta:generate','API','生成 ETA','/eta',1422,1,0,0,NOW(),NOW()),
(245,1,NULL,'eta:refresh','API','刷新 ETA','/eta',1423,1,0,0,NOW(),NOW()),
(246,1,NULL,'eta:confirm','API','确认 ETA','/eta',1424,1,0,0,NOW(),NOW()),
(247,1,NULL,'exception:view','API','查看异常','/exception',1431,1,0,0,NOW(),NOW()),
(248,1,NULL,'exception:assign','API','受理分派异常','/exception',1432,1,0,0,NOW(),NOW()),
(249,1,NULL,'exception:escalate','API','升级异常','/exception',1433,1,0,0,NOW(),NOW()),
(250,1,NULL,'exception:resolve','API','解决异常','/exception',1434,1,0,0,NOW(),NOW()),
(251,1,NULL,'exception:close','API','关闭异常','/exception',1435,1,0,0,NOW(),NOW()),
(252,1,NULL,'exception:reopen','API','重开异常','/exception',1436,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (39: 470..508) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 14 条 239..252
(470,1,1,239,NOW()),(471,1,1,240,NOW()),(472,1,1,241,NOW()),(473,1,1,242,NOW()),
(474,1,1,243,NOW()),(475,1,1,244,NOW()),(476,1,1,245,NOW()),(477,1,1,246,NOW()),
(478,1,1,247,NOW()),(479,1,1,248,NOW()),(480,1,1,249,NOW()),(481,1,1,250,NOW()),
(482,1,1,251,NOW()),(483,1,1,252,NOW()),
-- order_operator (16): 5 条
(484,1,16,239,NOW()),(485,1,16,240,NOW()),(486,1,16,242,NOW()),(487,1,16,243,NOW()),
(488,1,16,247,NOW()),
-- order_supervisor (17): 6 条
(489,1,17,240,NOW()),(490,1,17,242,NOW()),(491,1,17,243,NOW()),(492,1,17,247,NOW()),
(493,1,17,249,NOW()),(494,1,17,252,NOW()),
-- customer_service (8): 6 条
(495,1,8,240,NOW()),(496,1,8,247,NOW()),(497,1,8,248,NOW()),(498,1,8,250,NOW()),
(499,1,8,251,NOW()),(500,1,8,252,NOW()),
-- cs_supervisor (9): 4 条
(501,1,9,240,NOW()),(502,1,9,247,NOW()),(503,1,9,249,NOW()),(504,1,9,252,NOW()),
-- cs_manager (10): 4 条
(505,1,10,240,NOW()),(506,1,10,247,NOW()),(507,1,10,249,NOW()),(508,1,10,252,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
