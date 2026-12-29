-- 迭代 4.55 — 需求预测（预测批次 / 货量预测 / 偏差校准）
-- 1) t_forecast_run   预测批次（PENDING→RUNNING→COMPLETED/FAILED；COMPLETED→RECALIBRATED）
-- 2) t_forecast_item  预测明细（每预测期一行：点预测 + 置信区间 + 校准实际/误差 + 阈值预警标记）
-- 3) 编号规则 id=25（FORECAST_RUN/FC）
-- 4) 状态机 FORECAST_RUN(4 条，守卫 role:order_supervisor)
-- 5) 权限 322..326(5) + 绑定 691..706(16)

CREATE TABLE IF NOT EXISTS t_forecast_run (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    run_no VARCHAR(32) NOT NULL COMMENT '预测批次号 FC-yyyyMMdd-0001',
    forecast_type VARCHAR(20) NOT NULL DEFAULT 'VOLUME' COMMENT 'VOLUME=货量预测',
    dimension_type VARCHAR(20) NOT NULL COMMENT 'GLOBAL/CUSTOMER/ROUTE',
    dimension_key VARCHAR(64) NULL COMMENT 'CUSTOMER=customerId / ROUTE=origin-dest；GLOBAL 为 NULL',
    granularity VARCHAR(10) NOT NULL COMMENT 'DAY/WEEK/MONTH',
    lookback_periods INT NOT NULL COMMENT '历史样本期数',
    horizon_periods INT NOT NULL COMMENT '预测期数',
    confidence_pct INT NOT NULL DEFAULT 90 COMMENT '置信档 80/90/95/99',
    alert_threshold DECIMAL(18,4) NULL COMMENT '预警阈值(kg)，可空',
    as_of_date DATE NOT NULL COMMENT '基准日',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/FAILED/RECALIBRATED',
    fail_reason VARCHAR(255) NULL,
    mape DECIMAL(10,4) NULL COMMENT '校准后 MAPE(百分数)',
    started_at DATETIME(3) NULL,
    completed_at DATETIME(3) NULL,
    recalibrated_at DATETIME(3) NULL,
    remark VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_forecast_run_no (tenant_id, run_no),
    KEY idx_forecast_run_status (tenant_id, status),
    CONSTRAINT chk_forecast_run_status CHECK (status IN ('PENDING','RUNNING','COMPLETED','FAILED','RECALIBRATED')),
    CONSTRAINT chk_forecast_run_dimension CHECK (dimension_type IN ('GLOBAL','CUSTOMER','ROUTE')),
    CONSTRAINT chk_forecast_run_granularity CHECK (granularity IN ('DAY','WEEK','MONTH')),
    CONSTRAINT chk_forecast_run_confidence CHECK (confidence_pct IN (80,90,95,99)),
    CONSTRAINT chk_forecast_run_periods CHECK (lookback_periods >= 1 AND horizon_periods >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='需求预测批次 (4.55)';

CREATE TABLE IF NOT EXISTS t_forecast_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL COMMENT 't_forecast_run.id',
    period_index INT NOT NULL COMMENT '预测期序号 1..horizon',
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    forecast_qty DECIMAL(18,4) NOT NULL COMMENT '点预测(kg)',
    lower_bound DECIMAL(18,4) NOT NULL COMMENT '区间下界(kg)',
    upper_bound DECIMAL(18,4) NOT NULL COMMENT '区间上界(kg)',
    actual_qty DECIMAL(18,4) NULL COMMENT '回填实际(kg)',
    abs_error DECIMAL(18,4) NULL COMMENT '|实际-预测|(kg)',
    alert_flag TINYINT(1) NOT NULL DEFAULT 0 COMMENT '1=预测值超阈值',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_forecast_item_period (run_id, period_index),
    CONSTRAINT chk_forecast_item_index CHECK (period_index >= 1),
    CONSTRAINT chk_forecast_item_interval CHECK (lower_bound >= 0 AND lower_bound <= forecast_qty AND forecast_qty <= upper_bound),
    CONSTRAINT chk_forecast_item_actuals CHECK (actual_qty IS NULL OR actual_qty >= 0),
    CONSTRAINT chk_forecast_item_error CHECK (abs_error IS NULL OR abs_error >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='需求预测明细 (4.55)';

-- --------------------------- 编号规则 (id=25) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(25, 1, 'FORECAST_RUN', 'FC', 'yyyyMMdd', 4, 'DAY', 0, '需求预测批次号 (4.55)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 FORECAST_RUN (4 条) ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('FORECAST_RUN', 0, 'PENDING',   'RUNNING',      'execute',     'role:order_supervisor', '启动预测计算',         10, NOW(), NOW(), 0, 1),
('FORECAST_RUN', 0, 'RUNNING',   'COMPLETED',    'complete',    'role:order_supervisor', '预测完成并落明细',     10, NOW(), NOW(), 0, 1),
('FORECAST_RUN', 0, 'RUNNING',   'FAILED',       'fail',        'role:order_supervisor', '预测失败',             10, NOW(), NOW(), 0, 1),
('FORECAST_RUN', 0, 'COMPLETED', 'RECALIBRATED', 'recalibrate', 'role:order_supervisor', '回填实际值并校准偏差', 10, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (322..326 共 5 个) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(322, 1, NULL, 'forecast:run:list',        'API', '预测批次-列表', '/forecast/runs', 1035, 1, 0, 0, NOW(), NOW()),
(323, 1, NULL, 'forecast:run:view',        'API', '预测批次-详情', '/forecast/runs', 1036, 1, 0, 0, NOW(), NOW()),
(324, 1, NULL, 'forecast:run:create',      'API', '预测批次-创建', '/forecast/runs', 1037, 1, 0, 0, NOW(), NOW()),
(325, 1, NULL, 'forecast:run:execute',     'API', '预测批次-执行', '/forecast/runs', 1038, 1, 0, 0, NOW(), NOW()),
(326, 1, NULL, 'forecast:run:recalibrate', 'API', '预测批次-校准', '/forecast/runs', 1039, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (691..706 共 16 行) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(691, 1, 1, 322, NOW()), (692, 1, 1, 323, NOW()), (693, 1, 1, 324, NOW()), (694, 1, 1, 325, NOW()), (695, 1, 1, 326, NOW()),
(696, 1, 17, 322, NOW()), (697, 1, 17, 323, NOW()), (698, 1, 17, 324, NOW()), (699, 1, 17, 325, NOW()), (700, 1, 17, 326, NOW()),
(701, 1, 16, 322, NOW()), (702, 1, 16, 323, NOW()), (703, 1, 16, 324, NOW()), (704, 1, 16, 325, NOW()),
(705, 1, 15, 322, NOW()), (706, 1, 15, 323, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
