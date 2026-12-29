-- 迭代 4.54 — WMS 库内作业（移库 / 盘点 / 波次拣货）
-- 1) wms_move_order + wms_move_line   移库单（同仓库位间，DRAFT→DONE/CANCELLED）
-- 2) wms_stock_count + wms_stock_count_line  盘点单（DRAFT→COUNTING→SUBMITTED→ADJUSTED/CLOSED）
-- 3) wms_pick_wave + wms_pick_task    拣货波次与任务（PENDING→PICKING→COMPLETED）
-- 4) 编号规则 id=22/23/24（WMS_WAVE/WMS_MOVE/WMS_COUNT）
-- 5) 状态机 WMS_PICK_WAVE(3) / WMS_MOVE(2) / WMS_STOCK_COUNT(6)
-- 6) 权限 305..321(17) + 绑定 634..690(57)

CREATE TABLE IF NOT EXISTS wms_move_order (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    move_no VARCHAR(32) NOT NULL COMMENT '移库单号 MV',
    warehouse_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/DONE/CANCELLED',
    reason VARCHAR(255) NULL,
    remark VARCHAR(500) NULL,
    executed_at DATETIME(3) NULL,
    cancelled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_move_no (tenant_id, move_no),
    KEY idx_wms_move_status (tenant_id, warehouse_id, status),
    CONSTRAINT chk_wms_move_status CHECK (status IN ('DRAFT','DONE','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 移库单 (4.54)';

CREATE TABLE IF NOT EXISTS wms_move_line (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    move_id BIGINT NOT NULL COMMENT 'wms_move_order.id',
    line_no INT NOT NULL,
    item_id BIGINT NOT NULL,
    from_location_id BIGINT NOT NULL,
    to_location_id BIGINT NOT NULL,
    qty DECIMAL(18,4) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_move_line (move_id, line_no),
    CONSTRAINT chk_wms_move_qty CHECK (qty > 0),
    CONSTRAINT chk_wms_move_loc_diff CHECK (from_location_id <> to_location_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 移库单行 (4.54)';

CREATE TABLE IF NOT EXISTS wms_stock_count (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    count_no VARCHAR(32) NOT NULL COMMENT '盘点单号 SC',
    warehouse_id BIGINT NOT NULL,
    scope_location_id BIGINT NULL COMMENT '盘点范围：库位（可空=全仓）',
    scope_item_id BIGINT NULL COMMENT '盘点范围：货品（可空=全品）',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/COUNTING/SUBMITTED/ADJUSTED/CLOSED/CANCELLED',
    remark VARCHAR(500) NULL,
    started_at DATETIME(3) NULL,
    submitted_at DATETIME(3) NULL,
    adjusted_at DATETIME(3) NULL,
    closed_at DATETIME(3) NULL,
    cancelled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_count_no (tenant_id, count_no),
    KEY idx_wms_count_status (tenant_id, warehouse_id, status),
    CONSTRAINT chk_wms_count_status CHECK (status IN ('DRAFT','COUNTING','SUBMITTED','ADJUSTED','CLOSED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 盘点单 (4.54)';

CREATE TABLE IF NOT EXISTS wms_stock_count_line (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    count_id BIGINT NOT NULL COMMENT 'wms_stock_count.id',
    line_no INT NOT NULL,
    location_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    book_qty DECIMAL(18,4) NOT NULL DEFAULT 0 COMMENT '账面快照数',
    actual_qty DECIMAL(18,4) NULL COMMENT '实盘数',
    diff_qty DECIMAL(18,4) NULL COMMENT '差异 actual - book',
    remark VARCHAR(255) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_count_line (count_id, line_no),
    UNIQUE KEY uk_wms_count_line_sku (count_id, location_id, item_id),
    CONSTRAINT chk_wms_count_book_qty CHECK (book_qty >= 0),
    CONSTRAINT chk_wms_count_actual_qty CHECK (actual_qty IS NULL OR actual_qty >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 盘点单行 (4.54)';

CREATE TABLE IF NOT EXISTS wms_pick_wave (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    wave_no VARCHAR(32) NOT NULL COMMENT '波次号 WV',
    warehouse_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PICKING/COMPLETED/CANCELLED',
    task_count INT NOT NULL DEFAULT 0,
    remark VARCHAR(500) NULL,
    started_at DATETIME(3) NULL,
    completed_at DATETIME(3) NULL,
    cancelled_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_wave_no (tenant_id, wave_no),
    KEY idx_wms_wave_status (tenant_id, warehouse_id, status),
    CONSTRAINT chk_wms_wave_status CHECK (status IN ('PENDING','PICKING','COMPLETED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 拣货波次 (4.54)';

CREATE TABLE IF NOT EXISTS wms_pick_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    wave_id BIGINT NOT NULL COMMENT 'wms_pick_wave.id',
    outbound_note_id BIGINT NOT NULL,
    outbound_line_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL COMMENT '拣货库位=出库行 source_location_id',
    item_id BIGINT NOT NULL,
    qty DECIMAL(18,4) NOT NULL COMMENT '应拣量（创建时剩余未拣量）',
    picked_qty DECIMAL(18,4) NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PICKING/PICKED/CANCELLED',
    picked_at DATETIME(3) NULL,
    seq_no INT NOT NULL COMMENT '波次内任务序号',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_wms_task_line (tenant_id, wave_id, outbound_line_id),
    KEY idx_wms_task_note (tenant_id, outbound_note_id),
    KEY idx_wms_task_wave (wave_id, status),
    CONSTRAINT chk_wms_task_qty CHECK (qty > 0),
    CONSTRAINT chk_wms_task_picked CHECK (picked_qty >= 0 AND picked_qty <= qty),
    CONSTRAINT chk_wms_task_status CHECK (status IN ('PENDING','PICKING','PICKED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='WMS 拣货任务 (4.54)';

-- --------------------------- 编号规则 (id=22..24) ---------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(22, 1, 'WMS_WAVE',  'WV', 'yyyyMMdd', 4, 'DAY', 0, '拣货波次单号 (4.54)'),
(23, 1, 'WMS_MOVE',  'MV', 'yyyyMMdd', 4, 'DAY', 0, 'WMS 移库单号 (4.54)'),
(24, 1, 'WMS_COUNT', 'SC', 'yyyyMMdd', 4, 'DAY', 0, 'WMS 盘点单号 (4.54)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- --------------------------- 状态机 WMS_PICK_WAVE / WMS_MOVE / WMS_STOCK_COUNT ---------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('WMS_PICK_WAVE', 0, 'PENDING', 'PICKING',   'pick',     'role:wms_clerk',   '首次拣货',   10, NOW(), NOW(), 0, 1),
('WMS_PICK_WAVE', 0, 'PICKING', 'COMPLETED', 'complete', 'role:wms_clerk',   '全部任务拣完', 10, NOW(), NOW(), 0, 1),
('WMS_PICK_WAVE', 0, 'PENDING', 'CANCELLED', 'cancel',   'role:wms_clerk',   '取消波次',   30, NOW(), NOW(), 0, 1),
('WMS_MOVE', 0, 'DRAFT', 'DONE',      'execute', 'role:wms_clerk', '执行移库', 10, NOW(), NOW(), 0, 1),
('WMS_MOVE', 0, 'DRAFT', 'CANCELLED', 'cancel',  'role:wms_clerk', '取消移库', 30, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'DRAFT',     'COUNTING',  'start',  'role:wms_clerk',   '开始盘点并快照账面数', 10, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'COUNTING',  'SUBMITTED', 'submit', 'role:wms_clerk',   '提交盘点（计算差异）', 10, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'SUBMITTED', 'ADJUSTED',  'adjust', 'role:wms_manager', '按差异调账',           10, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'SUBMITTED', 'CLOSED',    'close',  'role:wms_manager', '零差异关单',           10, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'DRAFT',     'CANCELLED', 'cancel', 'role:wms_clerk',   '取消草稿',             30, NOW(), NOW(), 0, 1),
('WMS_STOCK_COUNT', 0, 'COUNTING',  'CANCELLED', 'cancel', 'role:wms_clerk',   '盘点中取消',           31, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- --------------------------- 权限 (305..321 共 17 个) ---------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(305, 1, NULL, 'wms:wave:list',    'API', '波次-列表',     '/wms/pick-waves',   1018, 1, 0, 0, NOW(), NOW()),
(306, 1, NULL, 'wms:wave:create',  'API', '波次-创建',     '/wms/pick-waves',   1019, 1, 0, 0, NOW(), NOW()),
(307, 1, NULL, 'wms:wave:pick',    'API', '波次-拣货',     '/wms/pick-waves',   1020, 1, 0, 0, NOW(), NOW()),
(308, 1, NULL, 'wms:wave:cancel',  'API', '波次-取消',     '/wms/pick-waves',   1021, 1, 0, 0, NOW(), NOW()),
(309, 1, NULL, 'wms:move:list',    'API', '移库-列表',     '/wms/move-orders',  1022, 1, 0, 0, NOW(), NOW()),
(310, 1, NULL, 'wms:move:create',  'API', '移库-创建',     '/wms/move-orders',  1023, 1, 0, 0, NOW(), NOW()),
(311, 1, NULL, 'wms:move:update',  'API', '移库-更新/删除', '/wms/move-orders', 1024, 1, 0, 0, NOW(), NOW()),
(312, 1, NULL, 'wms:move:execute', 'API', '移库-执行',     '/wms/move-orders',  1025, 1, 0, 0, NOW(), NOW()),
(313, 1, NULL, 'wms:move:cancel',  'API', '移库-取消',     '/wms/move-orders',  1026, 1, 0, 0, NOW(), NOW()),
(314, 1, NULL, 'wms:count:list',   'API', '盘点-列表',     '/wms/stock-counts', 1027, 1, 0, 0, NOW(), NOW()),
(315, 1, NULL, 'wms:count:create', 'API', '盘点-创建',     '/wms/stock-counts', 1028, 1, 0, 0, NOW(), NOW()),
(316, 1, NULL, 'wms:count:update', 'API', '盘点-录数/补行', '/wms/stock-counts', 1029, 1, 0, 0, NOW(), NOW()),
(317, 1, NULL, 'wms:count:start',  'API', '盘点-开始',     '/wms/stock-counts', 1030, 1, 0, 0, NOW(), NOW()),
(318, 1, NULL, 'wms:count:submit', 'API', '盘点-提交',     '/wms/stock-counts', 1031, 1, 0, 0, NOW(), NOW()),
(319, 1, NULL, 'wms:count:adjust', 'API', '盘点-差异调整',  '/wms/stock-counts', 1032, 1, 0, 0, NOW(), NOW()),
(320, 1, NULL, 'wms:count:close',  'API', '盘点-关闭',     '/wms/stock-counts', 1033, 1, 0, 0, NOW(), NOW()),
(321, 1, NULL, 'wms:count:cancel', 'API', '盘点-取消',     '/wms/stock-counts', 1034, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- --------------------------- 角色绑定 (634..690 共 57 行) ---------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
(634, 1, 1, 305, NOW()), (635, 1, 1, 306, NOW()), (636, 1, 1, 307, NOW()), (637, 1, 1, 308, NOW()),
(638, 1, 1, 309, NOW()), (639, 1, 1, 310, NOW()), (640, 1, 1, 311, NOW()), (641, 1, 1, 312, NOW()),
(642, 1, 1, 313, NOW()), (643, 1, 1, 314, NOW()), (644, 1, 1, 315, NOW()), (645, 1, 1, 316, NOW()),
(646, 1, 1, 317, NOW()), (647, 1, 1, 318, NOW()), (648, 1, 1, 319, NOW()), (649, 1, 1, 320, NOW()),
(650, 1, 1, 321, NOW()),
(651, 1, 2, 305, NOW()), (652, 1, 2, 306, NOW()), (653, 1, 2, 307, NOW()), (654, 1, 2, 308, NOW()),
(655, 1, 2, 309, NOW()), (656, 1, 2, 310, NOW()), (657, 1, 2, 311, NOW()), (658, 1, 2, 312, NOW()),
(659, 1, 2, 313, NOW()), (660, 1, 2, 314, NOW()), (661, 1, 2, 315, NOW()), (662, 1, 2, 316, NOW()),
(663, 1, 2, 317, NOW()), (664, 1, 2, 318, NOW()), (665, 1, 2, 319, NOW()), (666, 1, 2, 320, NOW()),
(667, 1, 2, 321, NOW()),
(668, 1, 3, 305, NOW()), (669, 1, 3, 306, NOW()), (670, 1, 3, 307, NOW()), (671, 1, 3, 308, NOW()),
(672, 1, 3, 309, NOW()), (673, 1, 3, 310, NOW()), (674, 1, 3, 311, NOW()), (675, 1, 3, 312, NOW()),
(676, 1, 3, 313, NOW()), (677, 1, 3, 314, NOW()), (678, 1, 3, 315, NOW()), (679, 1, 3, 316, NOW()),
(680, 1, 3, 317, NOW()), (681, 1, 3, 318, NOW()), (682, 1, 3, 321, NOW()),
(683, 1, 4, 305, NOW()), (684, 1, 4, 308, NOW()), (685, 1, 4, 309, NOW()), (686, 1, 4, 313, NOW()),
(687, 1, 4, 314, NOW()), (688, 1, 4, 319, NOW()), (689, 1, 4, 320, NOW()), (690, 1, 4, 321, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
