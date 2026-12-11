-- ============================================================
-- 迭代 4.16 / G 切片：报关与关务
-- V1-V49 冻结；本迁移只新增 6 表 + CUSTOMS 状态机 + 编号 + 权限/主数据种子
-- ============================================================

CREATE TABLE IF NOT EXISTS t_customs_declaration (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    declaration_no         VARCHAR(32)     NOT NULL,
    customs_no             VARCHAR(32)     DEFAULT NULL,
    order_id               BIGINT          DEFAULT NULL,
    booking_id             BIGINT          DEFAULT NULL,
    bl_no                  VARCHAR(32)     DEFAULT NULL,
    declaration_type       VARCHAR(20)     NOT NULL DEFAULT 'EXPORT',
    trade_mode             VARCHAR(20)     DEFAULT NULL,
    transport_mode         VARCHAR(16)     DEFAULT NULL,
    origin_country         VARCHAR(8)      DEFAULT NULL,
    dest_country           VARCHAR(8)      DEFAULT NULL,
    decl_company_id        BIGINT          DEFAULT NULL,
    consignor_id           BIGINT          DEFAULT NULL,
    consignee_id           BIGINT          DEFAULT NULL,
    total_decl_value       DECIMAL(18,2)   DEFAULT NULL,
    total_tax              DECIMAL(18,2)   DEFAULT NULL,
    currency_code          VARCHAR(8)      DEFAULT NULL,
    exchange_rate          DECIMAL(12,6)   DEFAULT NULL,
    declaration_status     VARCHAR(24)     NOT NULL DEFAULT 'DRAFT',
    declare_at             DATETIME        DEFAULT NULL,
    release_at             DATETIME        DEFAULT NULL,
    inspection_required    TINYINT         NOT NULL DEFAULT 0,
    inspection_result      VARCHAR(20)     DEFAULT NULL,
    doc_status             VARCHAR(16)     NOT NULL DEFAULT 'MISSING',
    preclassify_hs_code    VARCHAR(16)     DEFAULT NULL,
    preclassify_result     VARCHAR(255)    DEFAULT NULL,
    compliance_checked     TINYINT         NOT NULL DEFAULT 0,
    compliance_result      VARCHAR(255)    DEFAULT NULL,
    request_id             VARCHAR(64)     NOT NULL COMMENT '申报幂等键',
    gateway_attempts       INT             NOT NULL DEFAULT 0,
    last_gateway_error     VARCHAR(255)    DEFAULT NULL,
    remark                 TEXT            DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customs_request (tenant_id, request_id),
    UNIQUE KEY uk_declaration_no (tenant_id, declaration_no),
    KEY idx_customs_order (tenant_id, order_id),
    KEY idx_customs_status (tenant_id, declaration_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='报关单';

CREATE TABLE IF NOT EXISTS t_customs_declaration_item (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    declaration_id         BIGINT          NOT NULL,
    item_no                INT             NOT NULL,
    hs_code                VARCHAR(16)     NOT NULL,
    cargo_name_cn          VARCHAR(255)    NOT NULL,
    cargo_name_en          VARCHAR(255)    DEFAULT NULL,
    brand                  VARCHAR(128)    DEFAULT NULL,
    model                  VARCHAR(128)    DEFAULT NULL,
    specs                  VARCHAR(255)    DEFAULT NULL,
    qty                    DECIMAL(18,4)   NOT NULL,
    unit                   VARCHAR(16)     DEFAULT NULL,
    unit_price             DECIMAL(18,4)   DEFAULT NULL,
    total_value            DECIMAL(18,2)   DEFAULT NULL,
    currency_code          VARCHAR(8)      DEFAULT NULL,
    origin_country         VARCHAR(8)      DEFAULT NULL,
    tax_amount             DECIMAL(18,2)   DEFAULT NULL,
    regulation_doc         VARCHAR(64)     DEFAULT NULL,
    doc_no                 VARCHAR(64)     DEFAULT NULL,
    regulation_doc_required TINYINT        NOT NULL DEFAULT 0,
    regulation_check_result VARCHAR(255)   DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_decl_item (tenant_id, declaration_id, item_no),
    KEY idx_decl_item_hs (tenant_id, hs_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='报关单明细';

CREATE TABLE IF NOT EXISTS t_customs_document (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    declaration_id         BIGINT          NOT NULL,
    doc_type               VARCHAR(32)     NOT NULL,
    doc_no                 VARCHAR(64)     DEFAULT NULL,
    issue_date             DATE            DEFAULT NULL,
    file_id                BIGINT          DEFAULT NULL,
    verify_status          VARCHAR(16)     NOT NULL DEFAULT 'PENDING',
    PRIMARY KEY (id),
    KEY idx_customs_doc (tenant_id, declaration_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='关务单证';

CREATE TABLE IF NOT EXISTS t_hs_code (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    hs_code                VARCHAR(16)     NOT NULL,
    description_cn         VARCHAR(500)    DEFAULT NULL,
    description_en         VARCHAR(500)    DEFAULT NULL,
    unit                   VARCHAR(16)     DEFAULT NULL,
    import_tax_rate        DECIMAL(8,4)    DEFAULT NULL,
    export_tax_rate        DECIMAL(8,4)    DEFAULT NULL,
    vat_rate               DECIMAL(8,4)    DEFAULT NULL,
    regulation_doc         VARCHAR(255)    DEFAULT NULL,
    is_dangerous           TINYINT         NOT NULL DEFAULT 0,
    is_special             TINYINT         NOT NULL DEFAULT 0,
    hs_version             VARCHAR(16)     NOT NULL DEFAULT '2026',
    effective_from         DATE            NOT NULL,
    preclassify_flag       TINYINT         NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_hs_code_version (tenant_id, hs_code, hs_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='HS 编码主数据';

CREATE TABLE IF NOT EXISTS t_country_region (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    country_code           VARCHAR(8)      NOT NULL,
    country_name_cn        VARCHAR(128)    DEFAULT NULL,
    country_name_en        VARCHAR(128)    DEFAULT NULL,
    region                 VARCHAR(32)     DEFAULT NULL,
    timezone               VARCHAR(32)     DEFAULT NULL,
    currency_code          VARCHAR(8)      DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_country_code (tenant_id, country_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='国家地区主数据';

CREATE TABLE IF NOT EXISTS t_customer_address (
    id                     BIGINT          NOT NULL,
    tenant_id              BIGINT          NOT NULL DEFAULT 1,
    created_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted                TINYINT         NOT NULL DEFAULT 0,
    version                INT             NOT NULL DEFAULT 0,
    customer_id            BIGINT          NOT NULL,
    address_type           VARCHAR(20)     NOT NULL,
    address_name           VARCHAR(128)    DEFAULT NULL,
    country                VARCHAR(8)      DEFAULT NULL,
    province               VARCHAR(64)     DEFAULT NULL,
    city                   VARCHAR(64)     DEFAULT NULL,
    address                VARCHAR(255)    DEFAULT NULL,
    contact_name           VARCHAR(64)     DEFAULT NULL,
    contact_phone          VARCHAR(32)     DEFAULT NULL,
    longitude              DECIMAL(12,6)   DEFAULT NULL,
    latitude               DECIMAL(12,6)   DEFAULT NULL,
    is_default             TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_customer_address (tenant_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='客户地址库';

-- --------------------------- 编号规则 ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES (9, 1, 'DEC', 'DEC', 'yyyyMMdd', 6, 'DAY', 0, '报关单号')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 seed (14) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, from_state, to_state, transition_name, guard_expression, description, sort_order, tenant_id, created_at, updated_at, deleted, version)
VALUES
('CUSTOMS','DRAFT','PENDING_DECLARE','pre_submit','role:customs_operator','提交资料',10,0,NOW(),NOW(),0,1),
('CUSTOMS','DRAFT','RETURNED','return','role:customs_operator','退回修改',11,0,NOW(),NOW(),0,1),
('CUSTOMS','RETURNED','DRAFT','redraft','role:customs_operator','重新编辑',12,0,NOW(),NOW(),0,1),
('CUSTOMS','PENDING_DECLARE','DECLARED','submit','role:customs_operator','单一窗口申报',20,0,NOW(),NOW(),0,1),
('CUSTOMS','PENDING_DECLARE','VOIDED','void','role:customs_supervisor','作废',21,0,NOW(),NOW(),0,1),
('CUSTOMS','DECLARED','INSPECTING','inspect','system','海关查验',30,0,NOW(),NOW(),0,1),
('CUSTOMS','DECLARED','RELEASED','release','system','直接放行',31,0,NOW(),NOW(),0,1),
('CUSTOMS','DECLARED','REJECTED','reject','system','海关退单',32,0,NOW(),NOW(),0,1),
('CUSTOMS','INSPECTING','RELEASED','release','system','查验通过',40,0,NOW(),NOW(),0,1),
('CUSTOMS','INSPECTING','INSPECTION_EXCEPTION','inspect_exception','system','查验异常',41,0,NOW(),NOW(),0,1),
('CUSTOMS','RELEASED','CLOSED','close','system','结关归档',50,0,NOW(),NOW(),0,1),
('CUSTOMS','DECLARED','CANCELLED','cancel','role:customs_supervisor','退关',60,0,NOW(),NOW(),0,1),
('CUSTOMS','RELEASED','CANCELLED','cancel','role:customs_supervisor','退关',61,0,NOW(),NOW(),0,1),
('CUSTOMS','DRAFT','VOIDED','void','role:customs_supervisor','作废',70,0,NOW(),NOW(),0,1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (12: 253..264) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(253,1,NULL,'customs:create','API','创建报关单','/customs',1501,1,0,0,NOW(),NOW()),
(254,1,NULL,'customs:view','API','查看报关单','/customs',1502,1,0,0,NOW(),NOW()),
(255,1,NULL,'customs:submit','API','申报报关单','/customs',1503,1,0,0,NOW(),NOW()),
(256,1,NULL,'customs:inspect','API','查验处理','/customs',1504,1,0,0,NOW(),NOW()),
(257,1,NULL,'customs:release','API','放行处理','/customs',1505,1,0,0,NOW(),NOW()),
(258,1,NULL,'customs:reject','API','退单处理','/customs',1506,1,0,0,NOW(),NOW()),
(259,1,NULL,'customs:close','API','结关处理','/customs',1507,1,0,0,NOW(),NOW()),
(260,1,NULL,'customs:cancel','API','退关处理','/customs',1508,1,0,0,NOW(),NOW()),
(261,1,NULL,'customs:void','API','作废报关单','/customs',1509,1,0,0,NOW(),NOW()),
(262,1,NULL,'customs:document:verify','API','核验单证','/customs/document',1511,1,0,0,NOW(),NOW()),
(263,1,NULL,'customs:hs:view','API','查看 HS 编码','/customs/hs',1512,1,0,0,NOW(),NOW()),
(264,1,NULL,'customer:customs:view','API','门户查看报关单','/customs',1513,1,0,0,NOW(),NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (29: 509..537) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- SUPER_ADMIN (1): 12 条 253..264
(509,1,1,253,NOW()),(510,1,1,254,NOW()),(511,1,1,255,NOW()),(512,1,1,256,NOW()),
(513,1,1,257,NOW()),(514,1,1,258,NOW()),(515,1,1,259,NOW()),(516,1,1,260,NOW()),
(517,1,1,261,NOW()),(518,1,1,262,NOW()),(519,1,1,263,NOW()),(520,1,1,264,NOW()),
-- order_operator (16): 3 条
(521,1,16,253,NOW()),(522,1,16,254,NOW()),(523,1,16,255,NOW()),
-- order_supervisor (17): 4 条
(524,1,17,254,NOW()),(525,1,17,257,NOW()),(526,1,17,260,NOW()),(527,1,17,261,NOW()),
-- customer_service (8): 3 条
(528,1,8,254,NOW()),(529,1,8,256,NOW()),(530,1,8,257,NOW()),
-- cs_supervisor (9): 3 条
(531,1,9,254,NOW()),(532,1,9,258,NOW()),(533,1,9,259,NOW()),
-- cs_manager (10): 3 条
(534,1,10,254,NOW()),(535,1,10,259,NOW()),(536,1,10,260,NOW()),
-- customer (14): 1 条
(537,1,14,264,NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);

-- --------------------------- HS / 国家地区样例 ---------------------------
INSERT INTO t_hs_code (id, tenant_id, hs_code, description_cn, description_en, unit,
    import_tax_rate, export_tax_rate, vat_rate, regulation_doc, is_dangerous, is_special,
    hs_version, effective_from, preclassify_flag, version)
VALUES
(1,1,'0101','活动马','Live horses','头',0.1000,0.0000,0.1300,'QUARANTINE',0,0,'2026','2026-01-01',1,0),
(2,1,'8471','自动数据处理设备','Automatic data processing machines','台',0.0000,0.1300,0.1300,NULL,0,0,'2026','2026-01-01',1,0),
(3,1,'2901','无环烃','Acyclic hydrocarbons','千克',0.0500,0.0000,0.1300,'DANGER_PERMIT',1,1,'2026','2026-01-01',1,0)
ON DUPLICATE KEY UPDATE description_cn = VALUES(description_cn);

INSERT INTO t_country_region (id, tenant_id, country_code, country_name_cn, country_name_en, region, timezone, currency_code, version)
VALUES
(1,1,'CN','中国','China','ASIA','Asia/Shanghai','CNY',0),
(2,1,'US','美国','United States','AMERICA','America/New_York','USD',0),
(3,1,'DE','德国','Germany','EUROPE','Europe/Berlin','EUR',0)
ON DUPLICATE KEY UPDATE country_name_cn = VALUES(country_name_cn);
