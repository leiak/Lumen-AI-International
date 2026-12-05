-- ============================================================
-- V48__booking_schema.sql (迭代 4.14 / 切片 E: 订舱与操作)
--
-- V1..V47 checksum 已冻结，一律不改。本文件包含:
--   1) 6 张订舱/提单/补料/集装箱表
--   2) BOOKING / BL / SI / CONTAINER 四套状态机 seed (tenant_id=0)
--   3) BK / BL / SI 单号规则 + 订舱域权限与角色绑定
-- 所有新种子用 ON DUPLICATE KEY UPDATE；本文件首次写完即冻结。
-- id 盘点 (迁移前实测): sys_number_rule max=3 (V46), sys_permission max=206 (V46),
--                      sys_role_permission max=403 (V46)。
-- 角色: 1=SUPER_ADMIN, 11=finance_ops, 14=customer, 16=order_operator, 17=order_supervisor。
-- ============================================================

CREATE TABLE IF NOT EXISTS t_booking (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    booking_no          VARCHAR(32)     NOT NULL COMMENT '订舱单号',
    order_id            BIGINT          NOT NULL COMMENT 't_order.id',
    carrier_id          BIGINT          DEFAULT NULL COMMENT 'wms_carrier.id, 不建 FK',
    vessel_name         VARCHAR(128)    DEFAULT NULL,
    voyage_no           VARCHAR(32)     DEFAULT NULL,
    origin_port         VARCHAR(64)     DEFAULT NULL,
    dest_port           VARCHAR(64)     DEFAULT NULL,
    etd                 DATE            DEFAULT NULL,
    eta                 DATE            DEFAULT NULL,
    cut_off_at          DATETIME        DEFAULT NULL,
    vgm_cut_off_at      DATETIME        DEFAULT NULL,
    si_cut_off_at       DATETIME        DEFAULT NULL,
    customs_cut_off_at  DATETIME        DEFAULT NULL,
    dgr_cut_off_at      DATETIME        DEFAULT NULL,
    booking_status      VARCHAR(32)     NOT NULL DEFAULT 'PENDING',
    booking_channel     VARCHAR(16)     NOT NULL DEFAULT 'EMAIL',
    booking_confirm_no  VARCHAR(64)     DEFAULT NULL COMMENT 'SO 号',
    contract_no         VARCHAR(64)     DEFAULT NULL,
    allocated_space     VARCHAR(64)     DEFAULT NULL,
    space_allocated_qty DECIMAL(18,3)   NOT NULL DEFAULT 0,
    request_id          VARCHAR(64)     NOT NULL COMMENT '外发幂等键',
    gateway_attempts    INT             NOT NULL DEFAULT 0,
    last_gateway_error  VARCHAR(255)    DEFAULT NULL,
    cutoff_flagged_at   DATETIME        DEFAULT NULL,
    vgm_flagged_at      DATETIME        DEFAULT NULL,
    si_flagged_at       DATETIME        DEFAULT NULL,
    customs_flagged_at  DATETIME        DEFAULT NULL,
    booking_by          BIGINT          DEFAULT NULL,
    remark              VARCHAR(500)    DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_booking_no (tenant_id, booking_no),
    UNIQUE KEY uk_booking_request (tenant_id, request_id),
    KEY idx_booking_order (tenant_id, order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订舱单';

CREATE TABLE IF NOT EXISTS t_booking_cargo (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    booking_id          BIGINT          NOT NULL,
    container_no        VARCHAR(16)     DEFAULT NULL,
    seal_no             VARCHAR(16)     DEFAULT NULL,
    container_type_code VARCHAR(16)     DEFAULT NULL,
    qty                 DECIMAL(18,3)   NOT NULL DEFAULT 0,
    weight_kg           DECIMAL(18,3)   NOT NULL DEFAULT 0,
    volume_cbm          DECIMAL(18,3)   NOT NULL DEFAULT 0,
    marks               VARCHAR(500)    DEFAULT NULL,
    cargo_desc          VARCHAR(500)    DEFAULT NULL,
    is_dangerous        TINYINT         NOT NULL DEFAULT 0,
    un_no               VARCHAR(16)     DEFAULT NULL,
    dgr_no              VARCHAR(32)     DEFAULT NULL,
    pickup_address_id   BIGINT          DEFAULT NULL,
    delivery_address_id BIGINT          DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_booking_cargo_booking (tenant_id, booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='订舱货物/柜明细';

CREATE TABLE IF NOT EXISTS t_bill_of_lading (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    bl_no               VARCHAR(32)     NOT NULL COMMENT '提单号',
    booking_id          BIGINT          NOT NULL,
    order_id            BIGINT          NOT NULL,
    bl_type             VARCHAR(32)     NOT NULL DEFAULT 'ORIGINAL',
    shipper_id          BIGINT          DEFAULT NULL,
    consignee_id        BIGINT          DEFAULT NULL,
    notify_party_id     BIGINT          DEFAULT NULL,
    bl_status           VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    release_type        VARCHAR(16)     DEFAULT NULL COMMENT 'ORIGINAL / TELEX / SWB',
    freight_term        VARCHAR(16)     DEFAULT NULL COMMENT 'PREPAID / COLLECT',
    is_original_count   INT             NOT NULL DEFAULT 0,
    settlement_confirmed TINYINT        NOT NULL DEFAULT 0 COMMENT '财务结清标记(本单门禁)',
    release_authorized_by BIGINT        DEFAULT NULL COMMENT '电放/放单授权人',
    issue_date          DATE            DEFAULT NULL,
    issue_place         VARCHAR(64)     DEFAULT NULL,
    released_at         DATETIME        DEFAULT NULL,
    released_to         VARCHAR(64)     DEFAULT NULL,
    telex_release_at    DATETIME        DEFAULT NULL,
    bl_amend_fee_amount DECIMAL(18,2)   NOT NULL DEFAULT 0,
    amend_reason        VARCHAR(500)    DEFAULT NULL,
    total_pkgs          DECIMAL(18,3)   NOT NULL DEFAULT 0,
    total_weight        DECIMAL(18,3)   NOT NULL DEFAULT 0,
    total_volume        DECIMAL(18,3)   NOT NULL DEFAULT 0,
    marks_and_nos       VARCHAR(500)    DEFAULT NULL,
    cargo_desc          VARCHAR(1000)   DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bl_no (tenant_id, bl_no),
    KEY idx_bl_booking (tenant_id, booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='提单';

CREATE TABLE IF NOT EXISTS t_bl_cargo (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    bl_id               BIGINT          NOT NULL,
    marks               VARCHAR(255)    DEFAULT NULL,
    cargo_desc          VARCHAR(500)    DEFAULT NULL,
    pkgs                DECIMAL(18,3)   NOT NULL DEFAULT 0,
    pkg_type            VARCHAR(32)     DEFAULT NULL,
    weight_kg           DECIMAL(18,3)   NOT NULL DEFAULT 0,
    volume_cbm          DECIMAL(18,3)   NOT NULL DEFAULT 0,
    hs_code             VARCHAR(16)     DEFAULT NULL,
    cargo_value         DECIMAL(18,2)   DEFAULT NULL,
    currency_code       CHAR(3)         DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_bl_cargo_bl (tenant_id, bl_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='提单货物明细';

CREATE TABLE IF NOT EXISTS t_shipping_instruction (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    si_no               VARCHAR(32)     NOT NULL COMMENT '补料单号',
    booking_id          BIGINT          NOT NULL,
    bl_id               BIGINT          DEFAULT NULL,
    si_status           VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    submit_at           DATETIME        DEFAULT NULL,
    confirm_at          DATETIME        DEFAULT NULL,
    reject_reason       VARCHAR(500)    DEFAULT NULL,
    vgm_weight_kg       DECIMAL(18,3)   DEFAULT NULL,
    vgm_method          VARCHAR(16)     DEFAULT NULL COMMENT 'WEIGH / CALCULATE',
    vgm_cert_no         VARCHAR(64)     DEFAULT NULL,
    ams_no              VARCHAR(32)     DEFAULT NULL,
    ens_no              VARCHAR(32)     DEFAULT NULL,
    afr_no              VARCHAR(32)     DEFAULT NULL,
    isr_no              VARCHAR(32)     DEFAULT NULL,
    is_dangerous        TINYINT         NOT NULL DEFAULT 0,
    si_completed_at     DATETIME        DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_si_no (tenant_id, si_no),
    KEY idx_si_booking (tenant_id, booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='补料(SI)';

CREATE TABLE IF NOT EXISTS t_container (
    id                  BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id           BIGINT          NOT NULL,
    container_no        VARCHAR(16)     NOT NULL COMMENT '承运柜号, 不由本模块生成',
    booking_id          BIGINT          NOT NULL,
    bl_id               BIGINT          DEFAULT NULL,
    container_type_code VARCHAR(16)     DEFAULT NULL,
    seal_no             VARCHAR(16)     DEFAULT NULL,
    seal_status         VARCHAR(16)     NOT NULL DEFAULT 'INTACT',
    carrier_id          BIGINT          DEFAULT NULL,
    vessel_name         VARCHAR(128)    DEFAULT NULL,
    voyage_no           VARCHAR(32)     DEFAULT NULL,
    etd                 DATE            DEFAULT NULL,
    eta                 DATE            DEFAULT NULL,
    atd                 DATE            DEFAULT NULL,
    ata                 DATE            DEFAULT NULL,
    current_status      VARCHAR(32)     NOT NULL DEFAULT 'PRE_PICKUP',
    gate_in_at          DATETIME        DEFAULT NULL,
    gate_out_at         DATETIME        DEFAULT NULL,
    loaded_at           DATETIME        DEFAULT NULL,
    discharged_at       DATETIME        DEFAULT NULL,
    pickup_address_id   BIGINT          DEFAULT NULL,
    delivery_address_id BIGINT          DEFAULT NULL,
    created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT         NOT NULL DEFAULT 0,
    version             INT             NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_container_no (tenant_id, container_no),
    KEY idx_container_booking (tenant_id, booking_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='集装箱动态';

-- --------------------------- 编号规则 ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (4, 1, 'BK', 'BK', 'yyyyMMdd', 6, 'DAY', 0, '订舱单号'),
       (5, 1, 'BL', 'BL', 'yyyyMMdd', 6, 'DAY', 0, '提单号'),
       (6, 1, 'SI', 'SI', 'yyyyMMdd', 6, 'DAY', 0, '补料单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed ---------------------------
-- 唯一键 (state_machine_code, from_state, to_state, tenant_id); 合法性以库表为准。
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('BOOKING','PENDING','APPLYING','submit','role:order_operator','提交订舱并外发',10,0,NOW(),NOW(),0,1),
('BOOKING','APPLYING','BOOKED','acknowledge','system','承运人回执接单',20,0,NOW(),NOW(),0,1),
('BOOKING','APPLYING','PENDING','reject','system','承运人拒绝',21,0,NOW(),NOW(),0,1),
('BOOKING','BOOKED','CONFIRMED','confirm','role:order_operator','舱位确认',30,0,NOW(),NOW(),0,1),
('BOOKING','CONFIRMED','ALLOCATED','allocate','role:order_operator','放舱',40,0,NOW(),NOW(),0,1),
('BOOKING','ALLOCATED','CUTOFF_PASSED','cutoff','system','截关已过',50,0,NOW(),NOW(),0,1),
('BOOKING','ALLOCATED','LOADED','load','system','装船',60,0,NOW(),NOW(),0,1),
('BOOKING','CUTOFF_PASSED','LOADED','load','system','截关后装船',61,0,NOW(),NOW(),0,1),
('BOOKING','APPLYING','RETURNED','return','role:order_operator','退舱',70,0,NOW(),NOW(),0,1),
('BOOKING','BOOKED','RETURNED','return','role:order_operator','退舱',71,0,NOW(),NOW(),0,1),
('BOOKING','CONFIRMED','RETURNED','return','role:order_operator','退舱',72,0,NOW(),NOW(),0,1),
('BOOKING','CONFIRMED','AMENDED','amend','role:order_supervisor','订舱变更',80,0,NOW(),NOW(),0,1),
('BOOKING','ALLOCATED','AMENDED','amend','role:order_supervisor','订舱变更',81,0,NOW(),NOW(),0,1),
('BOOKING','PENDING','CANCELLED','cancel','role:order_supervisor','取消',90,0,NOW(),NOW(),0,1),
('BOOKING','APPLYING','CANCELLED','cancel','role:order_supervisor','取消',91,0,NOW(),NOW(),0,1),
('BOOKING','BOOKED','CANCELLED','cancel','role:order_supervisor','取消',92,0,NOW(),NOW(),0,1),
('BOOKING','CONFIRMED','CANCELLED','cancel','role:order_supervisor','取消',93,0,NOW(),NOW(),0,1),
('BOOKING','ALLOCATED','CANCELLED','cancel','role:order_supervisor','取消',94,0,NOW(),NOW(),0,1),
('BOOKING','LOADED','COMPLETED','complete','system','航程完成',100,0,NOW(),NOW(),0,1),
('BOOKING','LOADED','IN_TRANSIT','depart','system','开船在途',101,0,NOW(),NOW(),0,1),
('BL','DRAFT','PENDING_CONFIRM','submit','role:order_operator','编制完成待客户确认',10,0,NOW(),NOW(),0,1),
('BL','PENDING_CONFIRM','CONFIRMED','confirm','role:customer','客户确认',20,0,NOW(),NOW(),0,1),
('BL','PENDING_CONFIRM','DRAFT','return','role:customer','客户驳回',21,0,NOW(),NOW(),0,1),
('BL','CONFIRMED','AMENDED','amend','role:order_supervisor','改单审批',30,0,NOW(),NOW(),0,1),
('BL','CONFIRMED','ISSUED','issue','role:order_operator','承运人签发',40,0,NOW(),NOW(),0,1),
('BL','ISSUED','RELEASED','release','role:finance_ops','放单',50,0,NOW(),NOW(),0,1),
('BL','ISSUED','TELEX_RELEASE','telex_release','role:finance_ops','电放',51,0,NOW(),NOW(),0,1),
('BL','DRAFT','VOIDED','void','role:order_supervisor','作废',60,0,NOW(),NOW(),0,1),
('BL','PENDING_CONFIRM','VOIDED','void','role:order_supervisor','作废',61,0,NOW(),NOW(),0,1),
('BL','CONFIRMED','VOIDED','void','role:order_supervisor','作废',62,0,NOW(),NOW(),0,1),
('BL','ISSUED','VOIDED','void','role:order_supervisor','作废',63,0,NOW(),NOW(),0,1),
('BL','AMENDED','VOIDED','void','role:order_supervisor','作废',64,0,NOW(),NOW(),0,1),
('SI','DRAFT','SUBMITTED','submit','role:order_operator','提交补料',10,0,NOW(),NOW(),0,1),
('SI','SUBMITTED','CONFIRMED','confirm','system','VGM/监管齐',20,0,NOW(),NOW(),0,1),
('SI','SUBMITTED','REJECTED','reject','role:order_operator','驳回',21,0,NOW(),NOW(),0,1),
('SI','CONFIRMED','COMPLETED','complete','system','提单确认后归档',30,0,NOW(),NOW(),0,1),
('CONTAINER','PRE_PICKUP','PICKED','pick','role:order_operator','提取空柜',10,0,NOW(),NOW(),0,1),
('CONTAINER','PICKED','STUFFED','stuff','role:order_operator','装箱完成',20,0,NOW(),NOW(),0,1),
('CONTAINER','STUFFED','GATED_IN','gate_in','system','进港',30,0,NOW(),NOW(),0,1),
('CONTAINER','GATED_IN','LOADED','load','system','装船',40,0,NOW(),NOW(),0,1),
('CONTAINER','LOADED','IN_TRANSIT','depart','system','开船',50,0,NOW(),NOW(),0,1),
('CONTAINER','IN_TRANSIT','DISCHARGED','discharge','system','卸船',60,0,NOW(),NOW(),0,1),
('CONTAINER','DISCHARGED','DELIVERED_OUT','deliver_out','system','提货出港',70,0,NOW(),NOW(),0,1),
('CONTAINER','DELIVERED_OUT','DISPATCHED','dispatch','role:order_operator','派送',80,0,NOW(),NOW(),0,1),
('CONTAINER','DISPATCHED','SIGNED','sign','system','签收',90,0,NOW(),NOW(),0,1),
('CONTAINER','PRE_PICKUP','EXCEPTION','exception','system','异常',95,0,NOW(),NOW(),0,1),
('CONTAINER','PICKED','EXCEPTION','exception','system','异常',96,0,NOW(),NOW(),0,1),
('CONTAINER','STUFFED','EXCEPTION','exception','system','异常',97,0,NOW(),NOW(),0,1),
('CONTAINER','GATED_IN','EXCEPTION','exception','system','异常',98,0,NOW(),NOW(),0,1),
('CONTAINER','LOADED','EXCEPTION','exception','system','异常',99,0,NOW(),NOW(),0,1),
('CONTAINER','IN_TRANSIT','EXCEPTION','exception','system','异常',100,0,NOW(),NOW(),0,1),
('CONTAINER','DISCHARGED','EXCEPTION','exception','system','异常',101,0,NOW(),NOW(),0,1),
('CONTAINER','DELIVERED_OUT','EXCEPTION','exception','system','异常',102,0,NOW(),NOW(),0,1),
('CONTAINER','DISPATCHED','EXCEPTION','exception','system','异常',103,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name),
    guard_expression = VALUES(guard_expression),
    description = VALUES(description),
    sort_order = VALUES(sort_order);

-- --------------------------- 权限 seed ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(207,1,NULL,'booking:create','API','创建订舱','/booking',1301,1,0,0,NOW(),NOW()),
(208,1,NULL,'booking:view','API','查看订舱','/booking',1302,1,0,0,NOW(),NOW()),
(209,1,NULL,'booking:submit','API','提交订舱','/booking',1303,1,0,0,NOW(),NOW()),
(210,1,NULL,'booking:acknowledge','API','回执订舱','/booking',1304,1,0,0,NOW(),NOW()),
(211,1,NULL,'booking:confirm','API','确认舱位','/booking',1305,1,0,0,NOW(),NOW()),
(212,1,NULL,'booking:allocate','API','放舱','/booking',1306,1,0,0,NOW(),NOW()),
(213,1,NULL,'booking:return','API','退舱','/booking',1307,1,0,0,NOW(),NOW()),
(214,1,NULL,'booking:amend','API','订舱变更','/booking',1308,1,0,0,NOW(),NOW()),
(215,1,NULL,'booking:cancel','API','取消订舱','/booking',1309,1,0,0,NOW(),NOW()),
(216,1,NULL,'booking:load','API','装船','/booking',1310,1,0,0,NOW(),NOW()),
(217,1,NULL,'bl:create','API','创建提单','/bl',1321,1,0,0,NOW(),NOW()),
(218,1,NULL,'bl:view','API','查看提单','/bl',1322,1,0,0,NOW(),NOW()),
(219,1,NULL,'bl:submit','API','提交提单复核','/bl',1323,1,0,0,NOW(),NOW()),
(220,1,NULL,'bl:confirm','API','确认提单','/bl',1324,1,0,0,NOW(),NOW()),
(221,1,NULL,'bl:return','API','驳回提单','/bl',1325,1,0,0,NOW(),NOW()),
(222,1,NULL,'bl:amend','API','提单改单','/bl',1326,1,0,0,NOW(),NOW()),
(223,1,NULL,'bl:issue','API','签发提单','/bl',1327,1,0,0,NOW(),NOW()),
(224,1,NULL,'bl:release','API','放单','/bl',1328,1,0,0,NOW(),NOW()),
(225,1,NULL,'bl:telex-release','API','电放','/bl',1329,1,0,0,NOW(),NOW()),
(226,1,NULL,'bl:void','API','作废提单','/bl',1330,1,0,0,NOW(),NOW()),
(227,1,NULL,'si:create','API','创建补料','/si',1341,1,0,0,NOW(),NOW()),
(228,1,NULL,'si:view','API','查看补料','/si',1342,1,0,0,NOW(),NOW()),
(229,1,NULL,'si:submit','API','提交补料','/si',1343,1,0,0,NOW(),NOW()),
(230,1,NULL,'si:confirm','API','确认补料','/si',1344,1,0,0,NOW(),NOW()),
(231,1,NULL,'si:reject','API','驳回补料','/si',1345,1,0,0,NOW(),NOW()),
(232,1,NULL,'si:complete','API','归档补料','/si',1346,1,0,0,NOW(),NOW()),
(233,1,NULL,'container:view','API','查看集装箱','/container',1351,1,0,0,NOW(),NOW()),
(234,1,NULL,'container:create','API','登记集装箱','/container',1352,1,0,0,NOW(),NOW()),
(235,1,NULL,'container:transition','API','推进集装箱节点','/container',1353,1,0,0,NOW(),NOW()),
(236,1,NULL,'customer:bl:view','API','客户查看提单','/portal/bl',1361,1,0,0,NOW(),NOW()),
(237,1,NULL,'customer:bl:confirm','API','客户确认提单','/portal/bl',1362,1,0,0,NOW(),NOW()),
(238,1,NULL,'customer:bl:return','API','客户驳回提单','/portal/bl',1363,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- SUPER_ADMIN: 全量 32 条 (404..435)
INSERT INTO sys_role_permission (id, role_id, permission_id, tenant_id, created_at)
VALUES
(404,1,207,1,NOW()),(405,1,208,1,NOW()),(406,1,209,1,NOW()),(407,1,210,1,NOW()),
(408,1,211,1,NOW()),(409,1,212,1,NOW()),(410,1,213,1,NOW()),(411,1,214,1,NOW()),
(412,1,215,1,NOW()),(413,1,216,1,NOW()),(414,1,217,1,NOW()),(415,1,218,1,NOW()),
(416,1,219,1,NOW()),(417,1,220,1,NOW()),(418,1,221,1,NOW()),(419,1,222,1,NOW()),
(420,1,223,1,NOW()),(421,1,224,1,NOW()),(422,1,225,1,NOW()),(423,1,226,1,NOW()),
(424,1,227,1,NOW()),(425,1,228,1,NOW()),(426,1,229,1,NOW()),(427,1,230,1,NOW()),
(428,1,231,1,NOW()),(429,1,232,1,NOW()),(430,1,233,1,NOW()),(431,1,234,1,NOW()),
(432,1,235,1,NOW()),(433,1,236,1,NOW()),(434,1,237,1,NOW()),(435,1,238,1,NOW()),
-- order_operator (16): 21 条 (436..456)
(436,16,207,1,NOW()),(437,16,208,1,NOW()),(438,16,209,1,NOW()),(439,16,210,1,NOW()),
(440,16,211,1,NOW()),(441,16,212,1,NOW()),(442,16,213,1,NOW()),(443,16,216,1,NOW()),
(444,16,217,1,NOW()),(445,16,218,1,NOW()),(446,16,219,1,NOW()),(447,16,222,1,NOW()),
(448,16,223,1,NOW()),(449,16,225,1,NOW()),(450,16,227,1,NOW()),(451,16,228,1,NOW()),
(452,16,229,1,NOW()),(453,16,232,1,NOW()),(454,16,233,1,NOW()),(455,16,234,1,NOW()),
(456,16,235,1,NOW()),
-- order_supervisor (17): 8 条 (457..464)
(457,17,208,1,NOW()),(458,17,214,1,NOW()),(459,17,215,1,NOW()),(460,17,218,1,NOW()),
(461,17,222,1,NOW()),(462,17,226,1,NOW()),(463,17,228,1,NOW()),(464,17,233,1,NOW()),
-- finance_ops (11): 2 条 (465..466)
(465,11,218,1,NOW()),(466,11,224,1,NOW()),
-- customer (14): 3 条 (467..469)
(467,14,236,1,NOW()),(468,14,237,1,NOW()),(469,14,238,1,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
