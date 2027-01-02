package com.lumen.cs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.CrmTicketLog;
import com.lumen.cs.entity.CsTicketUserRow;
import com.lumen.cs.event.CrmTicketEvent;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.cs.mapper.CrmTicketLogMapper;
import com.lumen.cs.mapper.CrmTicketMapper;
import com.lumen.cs.mapper.CsTicketUserMapper;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * CRM 服务工单服务实现（Iteration 4.61）.
 *
 * <p>状态机 {@code CRM_TICKET}（V69 seed）：
 * NEW → ASSIGNED → IN_PROGRESS → RESOLVED → CLOSED，NEW/ASSIGNED/IN_PROGRESS → CANCELLED。
 * 升级（escalate）不改状态、层级上限 3；满意度回访（rate）在 RESOLVED/CLOSED 且仅一次。
 */
@Service
@RequiredArgsConstructor
public class CrmTicketServiceImpl implements CrmTicketService {

    public static final String SM_TICKET = "CRM_TICKET";

    public static final String NEW = "NEW";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String RESOLVED = "RESOLVED";
    public static final String CLOSED = "CLOSED";
    public static final String CANCELLED = "CANCELLED";

    private static final String TYPE_OTHER = "OTHER";
    private static final String SOURCE_PHONE = "PHONE";
    private static final String PRIORITY_NORMAL = "NORMAL";

    private static final Set<String> TYPES =
            Set.of("COMPLAINT", "INQUIRY", "CLAIM", "SUGGESTION", "OTHER");
    private static final Set<String> SOURCES =
            Set.of("PHONE", "EMAIL", "PORTAL", "WECHAT", "OTHER");
    private static final Set<String> PRIORITIES =
            Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    private static final Set<String> CANCELABLE = Set.of(NEW, ASSIGNED, IN_PROGRESS);
    private static final int MAX_ESCALATION_LEVEL = 3;

    private final CrmTicketMapper ticketMapper;
    private final CrmTicketLogMapper logMapper;
    private final CsTicketUserMapper userMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final TicketSlaPolicy ticketSlaPolicy;

    // ------------------------------------------------------------------ create

    @Override
    @Transactional
    public CrmTicketDtos.View create(Long tenantId, Long operatorId, CrmTicketDtos.CreateRequest req) {
        if (tenantId == null || req == null || !hasText(req.title())) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "工单标题不能为空");
        }
        String type = normalizeEnum(req.ticketType(), TYPE_OTHER, TYPES, "ticketType");
        String source = normalizeEnum(req.source(), SOURCE_PHONE, SOURCES, "source");
        String priority = normalizeEnum(req.priority(), PRIORITY_NORMAL, PRIORITIES, "priority");

        CrmTicket ticket = new CrmTicket();
        ticket.setTenantId(tenantId);
        ticket.setTicketNo(numberGenerator.generate("CRM_TICKET"));
        ticket.setTitle(req.title().trim());
        ticket.setDescription(req.description());
        ticket.setTicketType(type);
        ticket.setSource(source);
        ticket.setPriority(priority);
        ticket.setStatus(NEW);
        ticket.setCustomerId(req.customerId());
        ticket.setOrderId(req.orderId());
        ticket.setExceptionId(req.exceptionId());
        ticket.setEscalated(false);
        ticket.setEscalationLevel(0);
        ticket.setCreatedBy(operatorId);
        ticket.setCreatedByName(nameOf(tenantId, operatorId));
        // 4.66：按租户+优先级回填 SLA 响应/解决时限（无配置留 null）
        ticketSlaPolicy.apply(tenantId, ticket);
        ticketMapper.insert(ticket);

        CrmTicketLog log = writeLog(ticket, "CREATE", NEW, NEW, operatorId, ticket.getCreatedByName(), null);
        publish(ticket, CrmTicketEvent.CREATED, NEW, NEW, operatorId, "创建工单");
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ query

    @Override
    public PageResult<CrmTicketDtos.View> page(Long tenantId, Long customerId, String status, String priority,
                                               String ticketType, Long assigneeId, String keyword,
                                               long current, long size) {
        long pageNum = Math.max(current, 1);
        long pageSize = Math.min(Math.max(size, 1), 200);
        LambdaQueryWrapper<CrmTicket> q = new LambdaQueryWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, tenantId)
                .orderByDesc(CrmTicket::getId);
        if (customerId != null) {
            q.eq(CrmTicket::getCustomerId, customerId);
        }
        if (hasText(status)) {
            q.eq(CrmTicket::getStatus, status.trim());
        }
        if (hasText(priority)) {
            q.eq(CrmTicket::getPriority, priority.trim());
        }
        if (hasText(ticketType)) {
            q.eq(CrmTicket::getTicketType, ticketType.trim());
        }
        if (assigneeId != null) {
            q.eq(CrmTicket::getAssigneeId, assigneeId);
        }
        if (hasText(keyword)) {
            String kw = keyword.trim();
            q.and(w -> w.like(CrmTicket::getTicketNo, kw).or().like(CrmTicket::getTitle, kw));
        }
        Page<CrmTicket> result = ticketMapper.selectPage(new Page<>(pageNum, pageSize), q);
        List<CrmTicketDtos.View> views = result.getRecords().stream()
                .map(t -> toView(t, List.of()))
                .toList();
        return PageResult.of(views, result.getTotal(), pageNum, pageSize);
    }

    @Override
    public CrmTicketDtos.View get(Long tenantId, Long ticketId) {
        CrmTicket ticket = require(tenantId, ticketId);
        List<CrmTicketLog> logs = logMapper.selectList(new LambdaQueryWrapper<CrmTicketLog>()
                .eq(CrmTicketLog::getTenantId, tenantId)
                .eq(CrmTicketLog::getTicketId, ticketId)
                .orderByAsc(CrmTicketLog::getId));
        return toView(ticket, logs);
    }

    @Override
    public List<CrmTicketDtos.AssigneeView> listAssignees(Long tenantId) {
        return userMapper.selectAssignableUsers(tenantId).stream()
                .map(u -> new CrmTicketDtos.AssigneeView(u.getId(), u.getUsername(), u.displayName()))
                .toList();
    }

    // ------------------------------------------------------------------ assign

    @Override
    @Transactional
    public CrmTicketDtos.View assign(Long tenantId, Long ticketId, Long operatorId,
                                     CrmTicketDtos.AssignRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || req.assigneeId() == null) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "assigneeId 不能为空");
        }
        String current = ticket.getStatus();
        boolean fresh = NEW.equals(current);
        boolean reassign = ASSIGNED.equals(current) || IN_PROGRESS.equals(current);
        if (!fresh && !reassign) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "当前状态不允许分派");
        }
        CsTicketUserRow assignee = userMapper.selectUser(tenantId, req.assigneeId());
        if (assignee == null) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "处理人不存在或已停用");
        }
        String operatorName = nameOf(tenantId, operatorId);
        LocalDateTime now = LocalDateTime.now();
        String assigneeName = assignee.displayName();
        CrmTicketLog log;
        if (fresh) {
            transition(ticket, NEW, ASSIGNED, u -> {
                u.setAssigneeId(assignee.getId());
                u.setAssigneeName(assigneeName);
                u.setAssignedAt(now);
            });
            log = writeLog(ticket, "ASSIGN", NEW, ASSIGNED, operatorId, operatorName,
                    "分派给 " + assigneeName);
            publish(ticket, CrmTicketEvent.ASSIGNED, NEW, ASSIGNED, operatorId, "分派给 " + assigneeName);
        } else {
            CrmTicket update = new CrmTicket();
            update.setAssigneeId(assignee.getId());
            update.setAssigneeName(assigneeName);
            update.setAssignedAt(now);
            int affected = ticketMapper.update(update, new LambdaUpdateWrapper<CrmTicket>()
                    .eq(CrmTicket::getTenantId, tenantId)
                    .eq(CrmTicket::getId, ticketId)
                    .eq(CrmTicket::getStatus, current));
            if (affected == 0) {
                throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "工单状态已变更，请刷新后重试");
            }
            ticket.setAssigneeId(assignee.getId());
            ticket.setAssigneeName(assigneeName);
            ticket.setAssignedAt(now);
            log = writeLog(ticket, "ASSIGN", current, current, operatorId, operatorName,
                    "改派给 " + assigneeName);
        }
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ start / resolve / close

    @Override
    @Transactional
    public CrmTicketDtos.View start(Long tenantId, Long ticketId, Long operatorId) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (!ASSIGNED.equals(ticket.getStatus())) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "仅已分派工单可开始处理");
        }
        LocalDateTime now = LocalDateTime.now();
        transition(ticket, ASSIGNED, IN_PROGRESS, u -> u.setStartedAt(now));
        String operatorName = nameOf(tenantId, operatorId);
        CrmTicketLog log = writeLog(ticket, "START", ASSIGNED, IN_PROGRESS, operatorId, operatorName, null);
        publish(ticket, CrmTicketEvent.STARTED, ASSIGNED, IN_PROGRESS, operatorId, "开始处理");
        return toView(ticket, List.of(log));
    }

    @Override
    @Transactional
    public CrmTicketDtos.View resolve(Long tenantId, Long ticketId, Long operatorId,
                                      CrmTicketDtos.ResolveRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || !hasText(req.resolution())) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "解决方案不能为空");
        }
        if (!IN_PROGRESS.equals(ticket.getStatus())) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "仅处理中工单可解决");
        }
        String resolution = req.resolution().trim();
        LocalDateTime now = LocalDateTime.now();
        transition(ticket, IN_PROGRESS, RESOLVED, u -> {
            u.setResolution(resolution);
            u.setResolvedAt(now);
        });
        String operatorName = nameOf(tenantId, operatorId);
        CrmTicketLog log = writeLog(ticket, "RESOLVE", IN_PROGRESS, RESOLVED, operatorId, operatorName, resolution);
        publish(ticket, CrmTicketEvent.RESOLVED, IN_PROGRESS, RESOLVED, operatorId, resolution);
        return toView(ticket, List.of(log));
    }

    @Override
    @Transactional
    public CrmTicketDtos.View close(Long tenantId, Long ticketId, Long operatorId) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (!RESOLVED.equals(ticket.getStatus())) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "仅已解决工单可关闭");
        }
        LocalDateTime now = LocalDateTime.now();
        transition(ticket, RESOLVED, CLOSED, u -> u.setClosedAt(now));
        String operatorName = nameOf(tenantId, operatorId);
        CrmTicketLog log = writeLog(ticket, "CLOSE", RESOLVED, CLOSED, operatorId, operatorName, null);
        publish(ticket, CrmTicketEvent.CLOSED, RESOLVED, CLOSED, operatorId, "关闭工单");
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ cancel

    @Override
    @Transactional
    public CrmTicketDtos.View cancel(Long tenantId, Long ticketId, Long operatorId,
                                     CrmTicketDtos.CancelRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || !hasText(req.reason())) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "取消原因不能为空");
        }
        String current = ticket.getStatus();
        if (!CANCELABLE.contains(current)) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "当前状态不允许取消");
        }
        String reason = req.reason().trim();
        LocalDateTime now = LocalDateTime.now();
        transition(ticket, current, CANCELLED, u -> {
            u.setCancelReason(reason);
            u.setCancelledAt(now);
        });
        String operatorName = nameOf(tenantId, operatorId);
        CrmTicketLog log = writeLog(ticket, "CANCEL", current, CANCELLED, operatorId, operatorName, reason);
        publish(ticket, CrmTicketEvent.CANCELLED, current, CANCELLED, operatorId, reason);
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ escalate

    @Override
    @Transactional
    public CrmTicketDtos.View escalate(Long tenantId, Long ticketId, Long operatorId,
                                       CrmTicketDtos.EscalateRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || !hasText(req.reason())) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "升级原因不能为空");
        }
        String current = ticket.getStatus();
        if (!CANCELABLE.contains(current)) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "当前状态不允许升级");
        }
        int level = ticket.getEscalationLevel() == null ? 0 : ticket.getEscalationLevel();
        if (level >= MAX_ESCALATION_LEVEL) {
            throw new CsException(CsErrorCode.TICKET_ESCALATION_LIMIT);
        }
        int nextLevel = level + 1;
        CrmTicket update = new CrmTicket();
        update.setEscalationLevel(nextLevel);
        update.setEscalated(true);
        int affected = ticketMapper.update(update, new LambdaUpdateWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, tenantId)
                .eq(CrmTicket::getId, ticketId)
                .eq(CrmTicket::getStatus, current)
                .eq(CrmTicket::getEscalationLevel, level));
        if (affected == 0) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "工单状态已变更，请刷新后重试");
        }
        ticket.setEscalationLevel(nextLevel);
        ticket.setEscalated(true);
        String operatorName = nameOf(tenantId, operatorId);
        String reason = req.reason().trim();
        CrmTicketLog log = writeLog(ticket, "ESCALATE", current, current, operatorId, operatorName, reason);
        publish(ticket, CrmTicketEvent.ESCALATED, current, current, operatorId, reason);
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ rate

    @Override
    @Transactional
    public CrmTicketDtos.View rate(Long tenantId, Long ticketId, Long operatorId,
                                   CrmTicketDtos.RateRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || req.rating() == null || req.rating() < 1 || req.rating() > 5) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "满意度评分须在 1-5 之间");
        }
        String current = ticket.getStatus();
        if (!RESOLVED.equals(current) && !CLOSED.equals(current)) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "仅已解决或已关闭工单可回访");
        }
        if (ticket.getRatedAt() != null) {
            throw new CsException(CsErrorCode.TICKET_ALREADY_RATED);
        }
        int rating = req.rating();
        String comment = req.comment() == null ? null : req.comment().trim();
        LocalDateTime now = LocalDateTime.now();
        CrmTicket update = new CrmTicket();
        update.setSatisfactionRating(rating);
        update.setSatisfactionComment(comment);
        update.setRatedAt(now);
        int affected = ticketMapper.update(update, new LambdaUpdateWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, tenantId)
                .eq(CrmTicket::getId, ticketId)
                .eq(CrmTicket::getStatus, current)
                .isNull(CrmTicket::getRatedAt));
        if (affected == 0) {
            throw new CsException(CsErrorCode.TICKET_ALREADY_RATED);
        }
        ticket.setSatisfactionRating(rating);
        ticket.setSatisfactionComment(comment);
        ticket.setRatedAt(now);
        String operatorName = nameOf(tenantId, operatorId);
        String content = rating + " 星" + (hasText(comment) ? "：" + comment : "");
        CrmTicketLog log = writeLog(ticket, "RATE", current, current, operatorId, operatorName, content);
        publish(ticket, CrmTicketEvent.RATED, current, current, operatorId, content);
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ comment

    @Override
    @Transactional
    public CrmTicketDtos.View comment(Long tenantId, Long ticketId, Long operatorId,
                                      CrmTicketDtos.CommentRequest req) {
        CrmTicket ticket = require(tenantId, ticketId);
        if (req == null || !hasText(req.content())) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "备注内容不能为空");
        }
        String operatorName = nameOf(tenantId, operatorId);
        String current = ticket.getStatus();
        CrmTicketLog log = writeLog(ticket, "COMMENT", current, current, operatorId, operatorName,
                req.content().trim());
        return toView(ticket, List.of(log));
    }

    // ------------------------------------------------------------------ helpers

    private CrmTicket require(Long tenantId, Long ticketId) {
        CrmTicket ticket = ticketMapper.selectOne(new LambdaQueryWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, tenantId)
                .eq(CrmTicket::getId, ticketId));
        if (ticket == null) {
            throw new CsException(CsErrorCode.TICKET_NOT_FOUND);
        }
        return ticket;
    }

    private void transition(CrmTicket ticket, String from, String to, Consumer<CrmTicket> mutator) {
        try {
            stateMachineEngine.assertTransition(SM_TICKET, from, to);
        } catch (StateMachineException e) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID);
        }
        CrmTicket update = new CrmTicket();
        update.setStatus(to);
        mutator.accept(update);
        int affected = ticketMapper.update(update, new LambdaUpdateWrapper<CrmTicket>()
                .eq(CrmTicket::getTenantId, ticket.getTenantId())
                .eq(CrmTicket::getId, ticket.getId())
                .eq(CrmTicket::getStatus, from));
        if (affected == 0) {
            throw new CsException(CsErrorCode.TICKET_STATE_TRANSITION_INVALID, "工单状态已变更，请刷新后重试");
        }
        ticket.setStatus(to);
        mutator.accept(ticket);
    }

    private CrmTicketLog writeLog(CrmTicket ticket, String action, String from, String to,
                                  Long operatorId, String operatorName, String content) {
        CrmTicketLog log = new CrmTicketLog();
        log.setTenantId(ticket.getTenantId());
        log.setTicketId(ticket.getId());
        log.setAction(action);
        log.setFromStatus(from);
        log.setToStatus(to);
        log.setOperatorId(operatorId);
        log.setOperatorName(operatorName);
        log.setContent(content);
        logMapper.insert(log);
        return log;
    }

    private void publish(CrmTicket ticket, String eventType, String from, String to,
                         Long operatorId, String reason) {
        eventBus.publish(CrmTicketEvent.of(eventType, ticket.getTenantId(), ticket.getId(),
                ticket.getTicketNo(), from, to, ticket.getPriority(), ticket.getAssigneeId(),
                operatorId, reason));
    }

    private String nameOf(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) {
            return null;
        }
        CsTicketUserRow row = userMapper.selectUser(tenantId, userId);
        return row == null ? null : row.displayName();
    }

    private CrmTicketDtos.View toView(CrmTicket t, List<CrmTicketLog> logs) {
        List<CrmTicketDtos.LogView> logViews = logs == null ? List.of() : logs.stream()
                .map(l -> new CrmTicketDtos.LogView(l.getId(), l.getAction(), l.getFromStatus(),
                        l.getToStatus(), l.getOperatorId(), l.getOperatorName(), l.getContent(),
                        l.getCreatedAt()))
                .toList();
        return new CrmTicketDtos.View(
                t.getId(), t.getTicketNo(), t.getTitle(), t.getDescription(), t.getTicketType(),
                t.getSource(), t.getPriority(), t.getStatus(), t.getCustomerId(), t.getOrderId(),
                t.getExceptionId(), t.getAssigneeId(), t.getAssigneeName(), t.getEscalated(),
                t.getEscalationLevel(), t.getResolution(), t.getSatisfactionRating(),
                t.getSatisfactionComment(), t.getRatedAt(), t.getAssignedAt(), t.getStartedAt(),
                t.getResolvedAt(), t.getClosedAt(), t.getCancelledAt(), t.getCancelReason(),
                t.getCreatedBy(), t.getCreatedByName(),
                t.getSlaResponseDeadline(), t.getSlaResolveDeadline(),
                t.getSlaResponseBreached(), t.getSlaResolveBreached(),
                t.getCreatedAt(), t.getUpdatedAt(),
                logViews);
    }

    private static String normalizeEnum(String raw, String fallback, Set<String> allowed, String field) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new CsException(CsErrorCode.TICKET_INVALID_PARAM, "非法 " + field + ": " + raw);
        }
        return value;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
