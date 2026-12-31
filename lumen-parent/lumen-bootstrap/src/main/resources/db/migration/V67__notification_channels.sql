-- ============================================================
-- V67__notification_channels.sql  (Iteration 4.57 通知真实渠道与事件触达)
-- 内容:
--   1. notification_template 加 locale 列，唯一键改 (tenant_id, code, channel, locale)（多语言模板）
--   2. 新表 t_notification_message（消息管道：状态/重试/死信/去重/已读）与
--      t_notification_unsubscribe（退订表）
--   3. 编号规则 28 NOTIFICATION_MESSAGE:NTF
--   4. 状态机 NOTIFICATION_MESSAGE 6 条（guard=system, tenant_id=0）
--   5. 权限 336..340（5 个）+ 绑定 741..759（19 行）
--   6. 模板种子 id 2..23（5 场景 × zh-CN/en-US × EMAIL/IN_APP + 异常升级 SMS）
-- ============================================================

-- ------------------------------ 1. 模板表多语言 ------------------------------
ALTER TABLE notification_template
  ADD COLUMN locale VARCHAR(16) NOT NULL DEFAULT 'zh-CN' COMMENT '语言: zh-CN/en-US' AFTER channel,
  DROP INDEX uk_ntpl_tenant_code,
  ADD UNIQUE KEY uk_ntpl_tenant_channel_locale (tenant_id, code, channel, locale);

-- ------------------------------ 2. 消息管道 ------------------------------
CREATE TABLE t_notification_message (
  id                   BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id            BIGINT       NOT NULL,
  message_no           VARCHAR(64)  NOT NULL COMMENT '消息编号 NTFyyyyMMdd-0001',
  template_code        VARCHAR(64)  NOT NULL COMMENT '模板编码',
  channel              VARCHAR(16)  NOT NULL COMMENT '渠道: EMAIL/SMS/IM/IN_APP',
  locale               VARCHAR(16)  NOT NULL DEFAULT 'zh-CN' COMMENT '语言',
  receiver_user_id     BIGINT       DEFAULT NULL COMMENT '接收用户 id（IN_APP 必填）',
  receiver_customer_id BIGINT       DEFAULT NULL COMMENT '接收客户 id',
  receiver_addr        VARCHAR(256) NOT NULL COMMENT '接收地址（邮箱/手机号/user:<id>）',
  biz_type             VARCHAR(32)  DEFAULT NULL COMMENT '业务类型: ORDER/TRACKING/QUOTATION/BOOKING',
  biz_id               BIGINT       DEFAULT NULL COMMENT '业务主键',
  event_key            VARCHAR(64)  DEFAULT NULL COMMENT '触发事件键',
  subject              VARCHAR(256) DEFAULT NULL COMMENT '渲染后主题',
  content              TEXT         DEFAULT NULL COMMENT '渲染后正文',
  payload_json         VARCHAR(2048) DEFAULT NULL COMMENT '渲染变量 JSON',
  dedup_key            VARCHAR(160) DEFAULT NULL COMMENT '去重键（tenant:eventId:template:channel:addr）',
  status               VARCHAR(16)  NOT NULL COMMENT '状态: PENDING/SENDING/SENT/RETRYING/DEAD/SKIPPED',
  retry_count          INT          NOT NULL DEFAULT 0 COMMENT '已重试次数',
  max_retry            INT          NOT NULL DEFAULT 3 COMMENT '最大重试次数',
  next_retry_at        DATETIME     DEFAULT NULL COMMENT '下次重试时间',
  last_error           VARCHAR(512) DEFAULT NULL COMMENT '最近一次失败原因',
  sent_at              DATETIME     DEFAULT NULL COMMENT '发送成功时间',
  read_at              DATETIME     DEFAULT NULL COMMENT '已读时间（IN_APP）',
  created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted              TINYINT      NOT NULL DEFAULT 0,
  version              INT          NOT NULL DEFAULT 1,
  PRIMARY KEY (id),
  UNIQUE KEY uk_notif_msg_no (tenant_id, message_no),
  KEY idx_notif_msg_receiver (tenant_id, channel, receiver_user_id, read_at),
  KEY idx_notif_msg_status (tenant_id, status, next_retry_at),
  KEY idx_notif_msg_dedup (tenant_id, dedup_key, created_at),
  CONSTRAINT chk_notif_msg_channel CHECK (channel IN ('EMAIL','SMS','IM','IN_APP')),
  CONSTRAINT chk_notif_msg_status CHECK (status IN ('PENDING','SENDING','SENT','RETRYING','DEAD','SKIPPED')),
  CONSTRAINT chk_notif_msg_retry CHECK (retry_count >= 0 AND max_retry >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知消息（发送管道/站内信/重试）';

-- ------------------------------ 3. 退订表 ------------------------------
CREATE TABLE t_notification_unsubscribe (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  tenant_id     BIGINT       NOT NULL,
  channel       VARCHAR(16)  NOT NULL COMMENT '渠道: EMAIL/SMS',
  receiver_addr VARCHAR(256) NOT NULL COMMENT '退订地址（邮箱/手机号）',
  reason        VARCHAR(255) DEFAULT NULL COMMENT '退订原因',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_notif_unsub (tenant_id, channel, receiver_addr),
  CONSTRAINT chk_notif_unsub_channel CHECK (channel IN ('EMAIL','SMS'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知退订偏好';

-- ------------------------------ 4. 编号规则 ------------------------------
INSERT INTO sys_number_rule (id, tenant_id, code, prefix, date_format, seq_length, reset_policy, current_value, description)
VALUES
(28, 1, 'NOTIFICATION_MESSAGE', 'NTF', 'yyyyMMdd', 4, 'DAY', 0, '通知消息编号 (4.57)')
ON DUPLICATE KEY UPDATE
    prefix = VALUES(prefix), date_format = VALUES(date_format),
    seq_length = VALUES(seq_length), reset_policy = VALUES(reset_policy);

-- ------------------------------ 5. 状态机 NOTIFICATION_MESSAGE ------------------------------
INSERT INTO t_state_transition
    (state_machine_code, tenant_id, from_state, to_state, transition_name, guard_expression, description, sort_order, created_at, updated_at, deleted, version)
VALUES
('NOTIFICATION_MESSAGE', 0, 'PENDING',  'SENDING',  'dispatch', 'system', '消息出队发送', 10, NOW(), NOW(), 0, 1),
('NOTIFICATION_MESSAGE', 0, 'PENDING',  'SKIPPED',  'skip',     'system', '退订/限流/去重跳过', 20, NOW(), NOW(), 0, 1),
('NOTIFICATION_MESSAGE', 0, 'SENDING',  'SENT',     'sent',     'system', '渠道发送成功', 30, NOW(), NOW(), 0, 1),
('NOTIFICATION_MESSAGE', 0, 'SENDING',  'RETRYING', 'failed',   'system', '渠道失败进入重试', 40, NOW(), NOW(), 0, 1),
('NOTIFICATION_MESSAGE', 0, 'RETRYING', 'SENDING',  'retry',    'system', '到期重试', 50, NOW(), NOW(), 0, 1),
('NOTIFICATION_MESSAGE', 0, 'RETRYING', 'DEAD',     'dead',     'system', '重试耗尽转死信', 60, NOW(), NOW(), 0, 1)
ON DUPLICATE KEY UPDATE
    transition_name = VALUES(transition_name), description = VALUES(description);

-- ------------------------------ 6. 权限 336..340 ------------------------------
INSERT INTO sys_permission (id, tenant_id, parent_id, code, type, name, path, sort_order, status, version, deleted, created_at, updated_at)
VALUES
(336, 1, NULL, 'notification:message:list',      'API', '通知消息-列表', '/notification/messages',     1110, 1, 0, 0, NOW(), NOW()),
(337, 1, NULL, 'notification:message:view',      'API', '通知消息-详情', '/notification/messages',     1111, 1, 0, 0, NOW(), NOW()),
(338, 1, NULL, 'notification:message:retry',     'API', '通知消息-重试', '/notification/messages',     1112, 1, 0, 0, NOW(), NOW()),
(339, 1, NULL, 'notification:unsubscribe:list',  'API', '退订管理-列表', '/notification/unsubscribes', 1113, 1, 0, 0, NOW(), NOW()),
(340, 1, NULL, 'notification:unsubscribe:manage','API', '退订管理-恢复', '/notification/unsubscribes', 1114, 1, 0, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    name = VALUES(name), path = VALUES(path), sort_order = VALUES(sort_order);

-- ------------------------------ 7. 绑定 741..759 (19 行) ------------------------------
INSERT INTO sys_role_permission (id, tenant_id, role_id, permission_id, created_at) VALUES
-- 角色 1 超级管理员：5
(741, 1, 1, 336, NOW()),
(742, 1, 1, 337, NOW()),
(743, 1, 1, 338, NOW()),
(744, 1, 1, 339, NOW()),
(745, 1, 1, 340, NOW()),
-- 角色 8 客服专员：2 (list/view)
(746, 1, 8, 336, NOW()),
(747, 1, 8, 337, NOW()),
-- 角色 9 客服主管：3 (list/view/retry)
(748, 1, 9, 336, NOW()),
(749, 1, 9, 337, NOW()),
(750, 1, 9, 338, NOW()),
-- 角色 10 客服经理：3 (list/view/retry)
(751, 1, 10, 336, NOW()),
(752, 1, 10, 337, NOW()),
(753, 1, 10, 338, NOW()),
-- 角色 13 财务经理：2 (list/view)
(754, 1, 13, 336, NOW()),
(755, 1, 13, 337, NOW()),
-- 角色 16 操作：2 (list/view)
(756, 1, 16, 336, NOW()),
(757, 1, 16, 337, NOW()),
-- 角色 17 主管：2 (list/view)
(758, 1, 17, 336, NOW()),
(759, 1, 17, 337, NOW())
ON DUPLICATE KEY UPDATE
    role_id = VALUES(role_id), permission_id = VALUES(permission_id);

-- ------------------------------ 8. 模板种子 id 2..23 (22 行) ------------------------------
INSERT INTO notification_template (id, tenant_id, code, channel, locale, subject, content, vars, status, created_at, updated_at) VALUES
-- ORDER_STATUS
(2, 1, 'ORDER_STATUS', 'EMAIL', 'zh-CN', '委托单 ${orderNo} 状态更新：${toState}', '您的委托单 ${orderNo} 状态已由 ${fromState} 变更为 ${toState}（操作：${action}）。', 'orderNo,fromState,toState,action', 1, NOW(), NOW()),
(3, 1, 'ORDER_STATUS', 'EMAIL', 'en-US', 'Order ${orderNo} status: ${toState}', 'Your order ${orderNo} status changed from ${fromState} to ${toState} (action: ${action}).', 'orderNo,fromState,toState,action', 1, NOW(), NOW()),
(4, 1, 'ORDER_STATUS', 'IN_APP', 'zh-CN', '委托单 ${orderNo} 状态更新：${toState}', '您的委托单 ${orderNo} 状态已由 ${fromState} 变更为 ${toState}（操作：${action}）。', 'orderNo,fromState,toState,action', 1, NOW(), NOW()),
(5, 1, 'ORDER_STATUS', 'IN_APP', 'en-US', 'Order ${orderNo} status: ${toState}', 'Your order ${orderNo} status changed from ${fromState} to ${toState} (action: ${action}).', 'orderNo,fromState,toState,action', 1, NOW(), NOW()),
-- TRACKING_MILESTONE
(6, 1, 'TRACKING_MILESTONE', 'EMAIL', 'zh-CN', '委托单 ${orderNo} 运输里程碑：${mileCode}', '委托单 ${orderNo} 已到达里程碑 ${mileCode}。', 'orderNo,mileCode', 1, NOW(), NOW()),
(7, 1, 'TRACKING_MILESTONE', 'EMAIL', 'en-US', 'Order ${orderNo} milestone: ${mileCode}', 'Order ${orderNo} reached milestone ${mileCode}.', 'orderNo,mileCode', 1, NOW(), NOW()),
(8, 1, 'TRACKING_MILESTONE', 'IN_APP', 'zh-CN', '委托单 ${orderNo} 运输里程碑：${mileCode}', '委托单 ${orderNo} 已到达里程碑 ${mileCode}。', 'orderNo,mileCode', 1, NOW(), NOW()),
(9, 1, 'TRACKING_MILESTONE', 'IN_APP', 'en-US', 'Order ${orderNo} milestone: ${mileCode}', 'Order ${orderNo} reached milestone ${mileCode}.', 'orderNo,mileCode', 1, NOW(), NOW()),
-- EXCEPTION_ESCALATED (EMAIL/IN_APP/SMS)
(10, 1, 'EXCEPTION_ESCALATED', 'EMAIL', 'zh-CN', '运输异常升级：委托单 ${orderNo}', '委托单 ${orderNo} 的运输异常已升级（${reason}），请尽快处理。', 'orderNo,reason', 1, NOW(), NOW()),
(11, 1, 'EXCEPTION_ESCALATED', 'EMAIL', 'en-US', 'Shipment exception escalated: ${orderNo}', 'A shipment exception for order ${orderNo} has been escalated (${reason}). Please handle it as soon as possible.', 'orderNo,reason', 1, NOW(), NOW()),
(12, 1, 'EXCEPTION_ESCALATED', 'IN_APP', 'zh-CN', '运输异常升级：委托单 ${orderNo}', '委托单 ${orderNo} 的运输异常已升级（${reason}），请尽快处理。', 'orderNo,reason', 1, NOW(), NOW()),
(13, 1, 'EXCEPTION_ESCALATED', 'IN_APP', 'en-US', 'Shipment exception escalated: ${orderNo}', 'A shipment exception for order ${orderNo} has been escalated (${reason}). Please handle it as soon as possible.', 'orderNo,reason', 1, NOW(), NOW()),
(14, 1, 'EXCEPTION_ESCALATED', 'SMS', 'zh-CN', '运输异常升级', '委托单 ${orderNo} 的运输异常已升级（${reason}）。', 'orderNo,reason', 1, NOW(), NOW()),
(15, 1, 'EXCEPTION_ESCALATED', 'SMS', 'en-US', 'Shipment exception escalated', 'Order ${orderNo} exception escalated (${reason}).', 'orderNo,reason', 1, NOW(), NOW()),
-- QUOTATION_ISSUED
(16, 1, 'QUOTATION_ISSUED', 'EMAIL', 'zh-CN', '报价单 ${quotationId} 已发出', '您的报价单（编号 ${quotationId}）已发出，请登录客户门户查看并确认。', 'quotationId,inquiryId', 1, NOW(), NOW()),
(17, 1, 'QUOTATION_ISSUED', 'EMAIL', 'en-US', 'Quotation ${quotationId} issued', 'Your quotation ${quotationId} has been issued. Please log in to the customer portal to review and confirm.', 'quotationId,inquiryId', 1, NOW(), NOW()),
(18, 1, 'QUOTATION_ISSUED', 'IN_APP', 'zh-CN', '报价单 ${quotationId} 已发出', '您的报价单（编号 ${quotationId}）已发出，请登录客户门户查看并确认。', 'quotationId,inquiryId', 1, NOW(), NOW()),
(19, 1, 'QUOTATION_ISSUED', 'IN_APP', 'en-US', 'Quotation ${quotationId} issued', 'Your quotation ${quotationId} has been issued. Please log in to the customer portal to review and confirm.', 'quotationId,inquiryId', 1, NOW(), NOW()),
-- BOOKING_CONFIRMED
(20, 1, 'BOOKING_CONFIRMED', 'EMAIL', 'zh-CN', '订舱已确认：${bookingId}', '订舱（编号 ${bookingId}，委托单 ${orderNo}）已确认。', 'bookingId,orderNo', 1, NOW(), NOW()),
(21, 1, 'BOOKING_CONFIRMED', 'EMAIL', 'en-US', 'Booking confirmed: ${bookingId}', 'Booking ${bookingId} for order ${orderNo} has been confirmed.', 'bookingId,orderNo', 1, NOW(), NOW()),
(22, 1, 'BOOKING_CONFIRMED', 'IN_APP', 'zh-CN', '订舱已确认：${bookingId}', '订舱（编号 ${bookingId}，委托单 ${orderNo}）已确认。', 'bookingId,orderNo', 1, NOW(), NOW()),
(23, 1, 'BOOKING_CONFIRMED', 'IN_APP', 'en-US', 'Booking confirmed: ${bookingId}', 'Booking ${bookingId} for order ${orderNo} has been confirmed.', 'bookingId,orderNo', 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    subject = VALUES(subject), content = VALUES(content), vars = VALUES(vars), status = VALUES(status);
