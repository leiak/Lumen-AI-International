-- =========================================================================
-- V72 — 4.65 工单通知接线：crm.ticket.* 通知模板种子
--
-- 仅 seed，无表变更、无权限变更。
-- 模板 id 段：24..39 共 16 行（接 V67 的 2..23）：
--   TICKET_CREATED   EMAIL/IN_APP × zh-CN/en-US  → 24..27（客户，建单受理）
--   TICKET_STATUS    EMAIL/IN_APP × zh-CN/en-US  → 28..31（客户，started/resolved/closed/cancelled）
--   TICKET_ASSIGNED  IN_APP       × zh-CN/en-US  → 32..33（指派人提醒）
--   TICKET_ESCALATED EMAIL/IN_APP/SMS × zh/en     → 34..39（客户 + 内部邮箱，升级）
-- rated 不通知（满意度为内部质量数据，无接收方价值）。
-- 唯一键 (tenant_id, code, channel, locale)（V67 定义），幂等 upsert。
-- =========================================================================

INSERT INTO notification_template (id, tenant_id, code, channel, locale, subject, content, vars, status, created_at, updated_at) VALUES
-- TICKET_CREATED (vars: ticketNo,title)
(24, 1, 'TICKET_CREATED', 'EMAIL', 'zh-CN', '工单已受理：${ticketNo}', '您提交的服务工单 ${ticketNo}（${title}）已受理，我们将尽快安排专人处理，进展可在客户门户「我的工单」中查看。', 'ticketNo,title', 1, NOW(), NOW()),
(25, 1, 'TICKET_CREATED', 'EMAIL', 'en-US', 'Ticket received: ${ticketNo}', 'Your service ticket ${ticketNo} (${title}) has been received. We will assign a specialist soon. Track progress under "My Tickets" in the customer portal.', 'ticketNo,title', 1, NOW(), NOW()),
(26, 1, 'TICKET_CREATED', 'IN_APP', 'zh-CN', '工单已受理：${ticketNo}', '您提交的服务工单 ${ticketNo}（${title}）已受理，我们将尽快安排专人处理。', 'ticketNo,title', 1, NOW(), NOW()),
(27, 1, 'TICKET_CREATED', 'IN_APP', 'en-US', 'Ticket received: ${ticketNo}', 'Your service ticket ${ticketNo} (${title}) has been received and will be handled soon.', 'ticketNo,title', 1, NOW(), NOW()),
-- TICKET_STATUS (vars: ticketNo,fromStatus,toStatus)
(28, 1, 'TICKET_STATUS', 'EMAIL', 'zh-CN', '工单进展：${ticketNo} → ${toStatus}', '您的服务工单 ${ticketNo} 状态已由 ${fromStatus} 变更为 ${toStatus}，详情请登录客户门户查看。', 'ticketNo,fromStatus,toStatus', 1, NOW(), NOW()),
(29, 1, 'TICKET_STATUS', 'EMAIL', 'en-US', 'Ticket update: ${ticketNo} → ${toStatus}', 'Your service ticket ${ticketNo} status changed from ${fromStatus} to ${toStatus}. Please log in to the customer portal for details.', 'ticketNo,fromStatus,toStatus', 1, NOW(), NOW()),
(30, 1, 'TICKET_STATUS', 'IN_APP', 'zh-CN', '工单进展：${ticketNo} → ${toStatus}', '您的服务工单 ${ticketNo} 状态已由 ${fromStatus} 变更为 ${toStatus}。', 'ticketNo,fromStatus,toStatus', 1, NOW(), NOW()),
(31, 1, 'TICKET_STATUS', 'IN_APP', 'en-US', 'Ticket update: ${ticketNo} → ${toStatus}', 'Your service ticket ${ticketNo} status changed from ${fromStatus} to ${toStatus}.', 'ticketNo,fromStatus,toStatus', 1, NOW(), NOW()),
-- TICKET_ASSIGNED (vars: ticketNo)，IN_APP 仅指派人
(32, 1, 'TICKET_ASSIGNED', 'IN_APP', 'zh-CN', '新工单指派：${ticketNo}', '服务工单 ${ticketNo} 已指派给您，请及时跟进处理。', 'ticketNo', 1, NOW(), NOW()),
(33, 1, 'TICKET_ASSIGNED', 'IN_APP', 'en-US', 'Ticket assigned: ${ticketNo}', 'Service ticket ${ticketNo} has been assigned to you. Please follow up in time.', 'ticketNo', 1, NOW(), NOW()),
-- TICKET_ESCALATED (vars: ticketNo,reason)
(34, 1, 'TICKET_ESCALATED', 'EMAIL', 'zh-CN', '工单升级：${ticketNo}', '您的服务工单 ${ticketNo} 已升级处理（${reason}），我们将优先跟进，给您带来不便敬请谅解。', 'ticketNo,reason', 1, NOW(), NOW()),
(35, 1, 'TICKET_ESCALATED', 'EMAIL', 'en-US', 'Ticket escalated: ${ticketNo}', 'Your service ticket ${ticketNo} has been escalated (${reason}). We are prioritizing it and apologize for the inconvenience.', 'ticketNo,reason', 1, NOW(), NOW()),
(36, 1, 'TICKET_ESCALATED', 'IN_APP', 'zh-CN', '工单升级：${ticketNo}', '您的服务工单 ${ticketNo} 已升级处理（${reason}），我们将优先跟进。', 'ticketNo,reason', 1, NOW(), NOW()),
(37, 1, 'TICKET_ESCALATED', 'IN_APP', 'en-US', 'Ticket escalated: ${ticketNo}', 'Your service ticket ${ticketNo} has been escalated (${reason}). We are prioritizing it.', 'ticketNo,reason', 1, NOW(), NOW()),
(38, 1, 'TICKET_ESCALATED', 'SMS', 'zh-CN', '工单升级', '您的服务工单 ${ticketNo} 已升级处理（${reason}），我们将优先跟进。', 'ticketNo,reason', 1, NOW(), NOW()),
(39, 1, 'TICKET_ESCALATED', 'SMS', 'en-US', 'Ticket escalated', 'Your ticket ${ticketNo} has been escalated (${reason}) and is being prioritized.', 'ticketNo,reason', 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE
    subject = VALUES(subject), content = VALUES(content), vars = VALUES(vars), status = VALUES(status);
