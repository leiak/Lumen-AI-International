-- =========================================================================
-- V73 — 4.66 工单 SLA：计时配置 + 工单 SLA 字段
--
-- 1) t_ticket_sla_config：按租户×优先级的响应/解决时限配置，
--    唯一键 (tenant_id, priority)；seed id 1..4（tenant 1）：
--      LOW 480/2880、NORMAL 240/1440、HIGH 120/720、URGENT 60/240
-- 2) t_crm_ticket 加 4 列：
--      sla_response_deadline / sla_resolve_deadline  DATETIME(3) NULL（create 时按配置计算；无配置为 null）
--      sla_response_breached / sla_resolve_breached  TINYINT DEFAULT 0（幂等置位标记）
-- 无新权限/编号/状态机（扫描与联动为系统内部行为，SLA_BREACH 走 t_crm_ticket_log，
-- 该表 action 为 VARCHAR(24) 无 CHECK 约束）。
-- =========================================================================

CREATE TABLE t_ticket_sla_config (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id        BIGINT       NOT NULL,
  priority         VARCHAR(16)  NOT NULL COMMENT 'LOW/NORMAL/HIGH/URGENT',
  response_minutes INT          NOT NULL COMMENT '响应时限（分钟）',
  resolve_minutes  INT          NOT NULL COMMENT '解决时限（分钟）',
  created_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at       DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted          TINYINT      NOT NULL DEFAULT 0,
  version          INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_ticket_sla_tenant_priority (tenant_id, priority),
  CONSTRAINT chk_ticket_sla_priority CHECK (priority IN ('LOW','NORMAL','HIGH','URGENT')),
  CONSTRAINT chk_ticket_sla_minutes CHECK (response_minutes > 0 AND resolve_minutes >= response_minutes)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='CRM 工单 SLA 配置 (4.66)';

INSERT INTO t_ticket_sla_config (id, tenant_id, priority, response_minutes, resolve_minutes, created_at, updated_at) VALUES
(1, 1, 'LOW',    480, 2880, NOW(), NOW()),
(2, 1, 'NORMAL', 240, 1440, NOW(), NOW()),
(3, 1, 'HIGH',   120,  720, NOW(), NOW()),
(4, 1, 'URGENT',  60,  240, NOW(), NOW())
ON DUPLICATE KEY UPDATE
  response_minutes = VALUES(response_minutes),
  resolve_minutes  = VALUES(resolve_minutes);

ALTER TABLE t_crm_ticket
  ADD COLUMN sla_response_deadline DATETIME(3) NULL COMMENT 'SLA 响应时限 (4.66)',
  ADD COLUMN sla_resolve_deadline  DATETIME(3) NULL COMMENT 'SLA 解决时限 (4.66)',
  ADD COLUMN sla_response_breached TINYINT     NOT NULL DEFAULT 0 COMMENT '响应已超时 (4.66)',
  ADD COLUMN sla_resolve_breached  TINYINT     NOT NULL DEFAULT 0 COMMENT '解决已超时 (4.66)';

-- SLA_BREACH 流水动作（V69 的 CHECK 不含它）
ALTER TABLE t_crm_ticket_log DROP CHECK chk_crm_ticket_log_action;
ALTER TABLE t_crm_ticket_log ADD CONSTRAINT chk_crm_ticket_log_action
  CHECK (action IN ('CREATE','ASSIGN','START','RESOLVE','CLOSE','CANCEL','ESCALATE','RATE','COMMENT','SLA_BREACH'));
