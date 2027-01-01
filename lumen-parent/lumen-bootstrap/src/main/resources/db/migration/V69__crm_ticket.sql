-- 迭代 4.61 — CRM 服务工单最小闭环
-- 1) t_crm_ticket / t_crm_ticket_log：工单主表 + 处理流水（新建/分派/开始/解决/关闭/取消/升级/满意度/备注）
-- 2) 编号规则 id=29 CRM_TICKET（前缀 TK，按日重置）
-- 3) 状态机 CRM_TICKET 7 条（NEW→ASSIGNED→IN_PROGRESS→RESOLVED→CLOSED；NEW/ASSIGNED/IN_PROGRESS→CANCELLED）
-- 4) 权限 344..351（8 个 cs:ticket:*）+ 绑定 766..794（29 行：角色 1 全量、8 五个、9/10 全量）
-- id 盘点（迁移前实测）：sys_number_rule max=28 (V67)，sys_permission max=343 (V68)，
--                     sys_role_permission max=765 (V68)，flyway 最新 V68。

-- ------------------------------ 1. 工单表 ------------------------------
CREATE TABLE t_crm_ticket (
  id                    BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id             BIGINT       NOT NULL,
  ticket_no             VARCHAR(32)  NOT NULL COMMENT '工单编号 TKyyyyMMdd-NNNN',
  title                 VARCHAR(200) NOT NULL COMMENT '工单标题',
  description           TEXT         NULL COMMENT '问题描述',
  ticket_type           VARCHAR(20)  NOT NULL DEFAULT 'OTHER' COMMENT 'COMPLAINT/INQUIRY/CLAIM/SUGGESTION/OTHER',
  source                VARCHAR(20)  NOT NULL DEFAULT 'PHONE' COMMENT 'PHONE/EMAIL/PORTAL/WECHAT/OTHER',
  priority              VARCHAR(16)  NOT NULL DEFAULT 'NORMAL' COMMENT 'LOW/NORMAL/HIGH/URGENT',
  status                VARCHAR(20)  NOT NULL DEFAULT 'NEW' COMMENT 'NEW/ASSIGNED/IN_PROGRESS/RESOLVED/CLOSED/CANCELLED',
  customer_id           BIGINT       NULL COMMENT '关联客户（wms_customer.id，可空）',
  order_id              BIGINT       NULL COMMENT '关联货运委托单（t_order.id，可空）',
  exception_id          BIGINT       NULL COMMENT '关联派送异常（wms_delivery_exception.id，可空）',
  assignee_id           BIGINT       NULL COMMENT '处理人（sys_user.id）',
  assignee_name         VARCHAR(64)  NULL COMMENT '处理人姓名快照',
  escalated             TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已升级',
  escalation_level      INT          NOT NULL DEFAULT 0 COMMENT '升级层级 0..3',
  resolution            VARCHAR(1000) NULL COMMENT '解决方案',
  satisfaction_rating   TINYINT      NULL COMMENT '满意度 1..5',
  satisfaction_comment  VARCHAR(500) NULL COMMENT '满意度评语',
  rated_at              DATETIME(3)  NULL COMMENT '回访时间',
  assigned_at           DATETIME(3)  NULL COMMENT '分派时间',
  started_at            DATETIME(3)  NULL COMMENT '开始处理时间',
  resolved_at           DATETIME(3)  NULL COMMENT '解决时间',
  closed_at             DATETIME(3)  NULL COMMENT '关闭时间',
  cancelled_at          DATETIME(3)  NULL COMMENT '取消时间',
  cancel_reason         VARCHAR(500) NULL COMMENT '取消原因',
  created_by            BIGINT       NULL COMMENT '创建人（sys_user.id）',
  created_by_name       VARCHAR(64)  NULL COMMENT '创建人姓名快照',
  created_at            DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at            DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted               TINYINT      NOT NULL DEFAULT 0,
  version               INT          NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_crm_ticket_no (tenant_id, ticket_no),
  KEY idx_crm_ticket_status (tenant_id, status, created_at),
  KEY idx_crm_ticket_assignee (tenant_id, assignee_id, status),
  KEY idx_crm_ticket_customer (tenant_id, customer_id),
  CONSTRAINT chk_crm_ticket_type CHECK (ticket_type IN ('COMPLAINT','INQUIRY','CLAIM','SUGGESTION','OTHER')),
  CONSTRAINT chk_crm_ticket_source CHECK (source IN ('PHONE','EMAIL','PORTAL','WECHAT','OTHER')),
  CONSTRAINT chk_crm_ticket_priority CHECK (priority IN ('LOW','NORMAL','HIGH','URGENT')),
  CONSTRAINT chk_crm_ticket_status CHECK (status IN ('NEW','ASSIGNED','IN_PROGRESS','RESOLVED','CLOSED','CANCELLED')),
  CONSTRAINT chk_crm_ticket_escalation CHECK (escalation_level BETWEEN 0 AND 3),
  CONSTRAINT chk_crm_ticket_rating CHECK (satisfaction_rating IS NULL OR satisfaction_rating BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='CRM 服务工单 (4.61)';

CREATE TABLE t_crm_ticket_log (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  tenant_id     BIGINT        NOT NULL,
  ticket_id     BIGINT        NOT NULL COMMENT 't_crm_ticket.id',
  action        VARCHAR(24)   NOT NULL COMMENT 'CREATE/ASSIGN/START/RESOLVE/CLOSE/CANCEL/ESCALATE/RATE/COMMENT',
  from_status   VARCHAR(20)   NULL COMMENT '变更前状态',
  to_status     VARCHAR(20)   NULL COMMENT '变更后状态',
  operator_id   BIGINT        NULL COMMENT '操作人（sys_user.id）',
  operator_name VARCHAR(64)   NULL COMMENT '操作人姓名快照',
  content       VARCHAR(1000) NULL COMMENT '内容（原因/解决方案/评语/备注）',
  created_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted       TINYINT       NOT NULL DEFAULT 0,
  version       INT           NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_crm_ticket_log_ticket (tenant_id, ticket_id, id),
  CONSTRAINT chk_crm_ticket_log_action CHECK (action IN ('CREATE','ASSIGN','START','RESOLVE','CLOSE','CANCEL','ESCALATE','RATE','COMMENT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='CRM 工单处理流水 (4.61)';

-- ------------------------------ 2. 编号规则 ------------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(29, 1, 'CRM_TICKET', 'TK', 'yyyyMMdd', 4, 'DAY', 0, 'CRM 服务工单编号 (4.61)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- ------------------------------ 3. 状态机 CRM_TICKET ------------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('CRM_TICKET', 0, 'NEW',         'ASSIGNED',    'assign',  'system', '分派处理人', 10, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'NEW',         'CANCELLED',   'cancel',  'system', '取消工单',   20, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'ASSIGNED',    'IN_PROGRESS', 'start',   'system', '开始处理',   30, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'ASSIGNED',    'CANCELLED',   'cancel',  'system', '取消工单',   40, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'IN_PROGRESS', 'RESOLVED',    'resolve', 'system', '解决工单',   50, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'IN_PROGRESS', 'CANCELLED',   'cancel',  'system', '取消工单',   60, NOW(), NOW(), 0, 1),
('CRM_TICKET', 0, 'RESOLVED',    'CLOSED',      'close',   'system', '关闭工单',   70, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name),
    description = VALUES(description),
    sort_order = VALUES(sort_order);

-- ------------------------------ 4. 权限 344..351 ------------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(344, 1, NULL, 'cs:ticket:list',     'API', '服务工单-列表',     '/cs/tickets', 906, 1, 0, 0, NOW(), NOW()),
(345, 1, NULL, 'cs:ticket:view',     'API', '服务工单-详情',     '/cs/tickets', 907, 1, 0, 0, NOW(), NOW()),
(346, 1, NULL, 'cs:ticket:create',   'API', '服务工单-新建',     '/cs/tickets', 908, 1, 0, 0, NOW(), NOW()),
(347, 1, NULL, 'cs:ticket:assign',   'API', '服务工单-分派',     '/cs/tickets', 909, 1, 0, 0, NOW(), NOW()),
(348, 1, NULL, 'cs:ticket:handle',   'API', '服务工单-处理',     '/cs/tickets', 910, 1, 0, 0, NOW(), NOW()),
(349, 1, NULL, 'cs:ticket:close',    'API', '服务工单-关闭',     '/cs/tickets', 911, 1, 0, 0, NOW(), NOW()),
(350, 1, NULL, 'cs:ticket:escalate', 'API', '服务工单-升级',     '/cs/tickets', 912, 1, 0, 0, NOW(), NOW()),
(351, 1, NULL, 'cs:ticket:rate',     'API', '服务工单-满意度回访', '/cs/tickets', 913, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- ------------------------------ 5. 绑定 766..794 ------------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- 角色 1 SUPER_ADMIN：8
(766, 1, 1, 344, NOW()),
(767, 1, 1, 345, NOW()),
(768, 1, 1, 346, NOW()),
(769, 1, 1, 347, NOW()),
(770, 1, 1, 348, NOW()),
(771, 1, 1, 349, NOW()),
(772, 1, 1, 350, NOW()),
(773, 1, 1, 351, NOW()),
-- 角色 8 customer_service：list/view/create/handle/escalate（5）
(774, 1, 8, 344, NOW()),
(775, 1, 8, 345, NOW()),
(776, 1, 8, 346, NOW()),
(777, 1, 8, 348, NOW()),
(778, 1, 8, 350, NOW()),
-- 角色 9 cs_supervisor：8
(779, 1, 9, 344, NOW()),
(780, 1, 9, 345, NOW()),
(781, 1, 9, 346, NOW()),
(782, 1, 9, 347, NOW()),
(783, 1, 9, 348, NOW()),
(784, 1, 9, 349, NOW()),
(785, 1, 9, 350, NOW()),
(786, 1, 9, 351, NOW()),
-- 角色 10 cs_manager：8
(787, 1, 10, 344, NOW()),
(788, 1, 10, 345, NOW()),
(789, 1, 10, 346, NOW()),
(790, 1, 10, 347, NOW()),
(791, 1, 10, 348, NOW()),
(792, 1, 10, 349, NOW()),
(793, 1, 10, 350, NOW()),
(794, 1, 10, 351, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);
