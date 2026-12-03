-- ============================================================
-- V47__quotation_followup.sql (4.13 遗留收口)
--
-- V1..V46 checksum 已冻结，一律不改。本文件包含：
--   1) 客户授信额度表（占用/已用/可用）
--   2) 报价单：授信占用额 + 未锁定报价试算汇率
--   3) 委托单费用项：来源报价费用项 id
-- 所有新种子用 ON DUPLICATE KEY UPDATE；本文件首次写完即冻结。
-- ============================================================

CREATE TABLE IF NOT EXISTS t_customer_credit (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT          NOT NULL,
    customer_id     BIGINT          NOT NULL COMMENT 'wms_customer.id',
    credit_limit    DECIMAL(18,2)   NOT NULL DEFAULT 0 COMMENT '授信额度',
    credit_used     DECIMAL(18,2)   NOT NULL DEFAULT 0 COMMENT '已固化占用（转委托后）',
    credit_hold     DECIMAL(18,2)   NOT NULL DEFAULT 0 COMMENT '临时占用（已发送未转委托）',
    currency_code   CHAR(3)         NOT NULL DEFAULT 'CNY',
    created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version         INT             NOT NULL DEFAULT 0,
    deleted         TINYINT         NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_credit (tenant_id, customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='客户授信额度';

ALTER TABLE t_quotation
    ADD COLUMN credit_hold_amount DECIMAL(18,2) NOT NULL DEFAULT 0
        COMMENT '本报价占用的授信额（send 时占用，撤回/过期释放，转委托固化）',
    ADD COLUMN quote_fx_rate DECIMAL(12,6) NULL
        COMMENT '未锁定报价的试算汇率；send 后以 locked_fx_rate 为准';

ALTER TABLE t_order_service_item
    ADD COLUMN source_quotation_item_id BIGINT NULL COMMENT '来源报价费用项 id（QUOTATION 转委托）';

CREATE INDEX idx_order_service_quote_item ON t_order_service_item(tenant_id, source_quotation_item_id);
