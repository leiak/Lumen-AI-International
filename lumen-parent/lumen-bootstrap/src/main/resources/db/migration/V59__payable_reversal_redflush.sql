-- ============================================================
-- Iteration 4.46 — 应付冲销 / 红冲（PAID 逆向）
--   t_payable_reversal：独立流水表（不复用 t_payable，避免污染 uk_payable_po 与 AP 编号）
--   sys_number_rule 19 PRV（冲销单号）
--   t_state_transition SUPPLIER_PAYABLE: PAID → REVERSED @reverse
--   sys_permission 294 finance:payable:reverse / 295 finance:payable:redflush
--   sys_role_permission 615..618（SUPER_ADMIN(1) 与 finance_manager(13) 各 2 条）
-- 号段实测（4.45 后）：permission MAX=293、role_permission MAX=614、number_rule MAX=18。
-- ============================================================

-- 1. 冲销/红冲流水表
CREATE TABLE IF NOT EXISTS t_payable_reversal (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id        BIGINT       NOT NULL DEFAULT 1,
  reversal_no      VARCHAR(32)  NOT NULL COMMENT '冲销单号 PRV',
  source_payable_id BIGINT      NOT NULL COMMENT '原应付单 id',
  direction        VARCHAR(16)  NOT NULL COMMENT 'REVERSE 整单冲销 / RED 部分红冲',
  amount           DECIMAL(18,4) NOT NULL COMMENT '冲销/红冲金额（正数存储）',
  currency_code    VARCHAR(8)   NOT NULL DEFAULT 'CNY',
  reason           VARCHAR(255) NULL,
  operator_id      BIGINT       NULL,
  created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted          TINYINT      NOT NULL DEFAULT 0,
  version          INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_reversal_no (tenant_id, reversal_no),
  KEY idx_reversal_payable (tenant_id, source_payable_id),
  CONSTRAINT chk_reversal_amount CHECK (amount > 0),
  CONSTRAINT chk_reversal_direction CHECK (direction IN ('REVERSE','RED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应付冲销/红冲流水';

-- 1b. 放宽 t_payable 状态 CHECK（V57 原约束不含 REVERSED，整单冲销需写入该状态）
ALTER TABLE t_payable DROP CHECK chk_payable_status;
ALTER TABLE t_payable ADD CONSTRAINT chk_payable_status
    CHECK (status IN ('OPEN','APPROVED','PAID','CANCELLED','REVERSED'));

-- 2. 编号规则 PRV
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy,
                             current_value, description, created_at, updated_at, deleted, version)
VALUES (19, 1, 'PRV', 'PRV', 'yyyyMMdd', 4, 'DAY', 0, '应付冲销/红冲单号', NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE id = id;

-- 3. 状态机：PAID → REVERSED（整单冲销）
INSERT INTO t_state_transition (state_machine_code, from_state, to_state, transition_name,
                                guard_expression, description, sort_order, tenant_id,
                                created_at, updated_at, deleted, version)
VALUES ('SUPPLIER_PAYABLE', 'PAID', 'REVERSED', 'reverse', 'role:finance_manager',
        '已付款应付单整单冲销', 50, 0, NOW(), NOW(), 0, 1);

-- 4. 权限
INSERT INTO sys_permission (id, tenant_id, parent_id, type, code, name, path, sort_order, status, created_at, updated_at, deleted, version)
VALUES (294, 1, NULL, 'API', 'finance:payable:reverse',  '应付单冲销', '/finance/payables', 1021, 1, NOW(), NOW(), 0, 1),
       (295, 1, NULL, 'API', 'finance:payable:redflush', '应付单红冲', '/finance/payables', 1022, 1, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE id = id;

-- 5. 角色绑定（按 (role_id, permission_id) 排序）
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(615, 1, 1,  294, NOW()),
(616, 1, 1,  295, NOW()),
(617, 1, 13, 294, NOW()),
(618, 1, 13, 295, NOW())
ON DUPLICATE KEY UPDATE id = id;
