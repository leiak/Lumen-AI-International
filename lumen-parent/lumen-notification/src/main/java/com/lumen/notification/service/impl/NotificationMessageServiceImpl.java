package com.lumen.notification.service.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.notification.channel.ChannelProvider;
import com.lumen.notification.config.NotificationProperties;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.entity.NotificationMessage;
import com.lumen.notification.entity.NotificationSendLog;
import com.lumen.notification.entity.NotificationTemplate;
import com.lumen.notification.entity.NotificationUnsubscribe;
import com.lumen.notification.error.NotificationErrorCode;
import com.lumen.notification.error.NotificationException;
import com.lumen.notification.event.NotificationEvent;
import com.lumen.notification.mapper.NotificationMessageMapper;
import com.lumen.notification.mapper.NotificationSendLogMapper;
import com.lumen.notification.mapper.NotificationTemplateMapper;
import com.lumen.notification.mapper.NotificationUnsubscribeMapper;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.notification.service.NotificationRecipient;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 通知消息管道实现（4.57）：模板匹配/渲染、退订/去重/限流、渠道发送、重试与死信、事件发布. */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationMessageServiceImpl implements NotificationMessageService {

    public static final String CH_EMAIL = "EMAIL";
    public static final String CH_SMS = "SMS";
    public static final String CH_IM = "IM";
    public static final String CH_IN_APP = "IN_APP";

    public static final String ST_PENDING = "PENDING";
    public static final String ST_SENDING = "SENDING";
    public static final String ST_SENT = "SENT";
    public static final String ST_RETRYING = "RETRYING";
    public static final String ST_DEAD = "DEAD";

    private static final Set<String> CHANNELS = Set.of(CH_EMAIL, CH_SMS, CH_IM, CH_IN_APP);
    private static final String NO_RULE = "NOTIFICATION_MESSAGE";

    private final List<ChannelProvider> providers;
    private final NotificationTemplateMapper templateMapper;
    private final NotificationMessageMapper messageMapper;
    private final NotificationSendLogMapper sendLogMapper;
    private final NotificationUnsubscribeMapper unsubscribeMapper;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;
    private final NotificationProperties props;

    private Map<String, ChannelProvider> providerMap;

    private Map<String, ChannelProvider> providerMap() {
        if (providerMap == null) {
            providerMap = providers.stream()
                    .filter(p -> p.channel() != null)
                    .collect(Collectors.toMap(ChannelProvider::channel, p -> p, (a, b) -> a));
        }
        return providerMap;
    }

    /**
     * 事件触发入口。{@code REQUIRES_NEW}：outbox 监听器在 dispatcher 的新事务里执行，
     * 若触发出错加入同一事务会把外层标成 rollback-only（即使监听器 catch 了，提交时也会
     * UnexpectedRollbackException → outbox 重投/死信）。通知是旁路，必须独立事务，失败只影响本批消息。
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int trigger(Long tenantId, String templateCode, String eventKey, String bizType, Long bizId,
                       List<NotificationRecipient> recipients, Map<String, Object> vars, String dedupBase) {
        if (tenantId == null || templateCode == null || templateCode.isBlank()
                || recipients == null || recipients.isEmpty()) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now();
        int created = 0;
        for (NotificationRecipient r : recipients) {
            if (r == null || r.channel() == null || r.channel().isBlank()
                    || r.addr() == null || r.addr().isBlank()) {
                continue;
            }
            if (triggerOne(tenantId, templateCode, eventKey, bizType, bizId, r, vars, dedupBase, now)) {
                created++;
            }
        }
        return created;
    }

    private boolean triggerOne(Long tenantId, String templateCode, String eventKey, String bizType, Long bizId,
                               NotificationRecipient r, Map<String, Object> vars, String dedupBase,
                               LocalDateTime now) {
        String channel = r.channel().trim().toUpperCase(Locale.ROOT);
        if (!CHANNELS.contains(channel)) {
            throw new NotificationException(NotificationErrorCode.CHANNEL_UNSUPPORTED, "不支持的渠道: " + channel);
        }
        String locale = props.getDefaultLocale();
        NotificationTemplate tpl = findTemplate(tenantId, templateCode, channel, locale);
        if (tpl == null) {
            throw new NotificationException(NotificationErrorCode.TEMPLATE_NOT_FOUND,
                    "通知模板不存在: " + templateCode + "/" + channel + "/" + locale);
        }
        String addr = r.addr().trim();
        // 退订（EMAIL/SMS 按地址）
        if ((CH_EMAIL.equals(channel) || CH_SMS.equals(channel)) && isUnsubscribed(tenantId, channel, addr)) {
            log.info("通知跳过（已退订）: tenant={} channel={} addr={} template={}", tenantId, channel, addr, templateCode);
            return false;
        }
        // 去重（同事件 eventId 同模板同渠道同地址）
        String dedupKey = null;
        if (dedupBase != null && !dedupBase.isBlank()) {
            dedupKey = tenantId + ":" + dedupBase + ":" + templateCode + ":" + channel + ":" + addr;
            if (isDuplicate(tenantId, dedupKey, now)) {
                log.info("通知跳过（去重命中）: dedupKey={}", dedupKey);
                return false;
            }
        }
        // 每日上限
        if (props.getDailyLimit() > 0) {
            long today = countToday(tenantId, channel, now.toLocalDate().atStartOfDay());
            if (today >= props.getDailyLimit()) {
                log.warn("通知跳过（每日上限）: tenant={} channel={} limit={}", tenantId, channel, props.getDailyLimit());
                return false;
            }
        }
        NotificationMessage msg = new NotificationMessage();
        msg.setTenantId(tenantId);
        msg.setMessageNo(numberGenerator.generate(NO_RULE));
        msg.setTemplateCode(templateCode);
        msg.setChannel(channel);
        msg.setLocale(tpl.getLocale() == null ? locale : tpl.getLocale());
        msg.setReceiverUserId(r.userId());
        msg.setReceiverCustomerId(r.customerId());
        msg.setReceiverAddr(addr);
        msg.setBizType(bizType);
        msg.setBizId(bizId);
        msg.setEventKey(eventKey);
        msg.setSubject(render(tpl.getSubject(), vars));
        msg.setContent(render(tpl.getContent(), vars));
        msg.setPayloadJson(vars == null || vars.isEmpty() ? null : JSONUtil.toJsonStr(vars));
        msg.setDedupKey(dedupKey);
        msg.setStatus(ST_PENDING);
        msg.setRetryCount(0);
        msg.setMaxRetry(Math.max(0, props.getMaxRetry()));
        msg.setCreatedAt(now);
        messageMapper.insert(msg);
        attemptSend(msg, vars, now);
        return true;
    }

    @Override
    public PageResult<NotificationDtos.MessageVO> page(long pageNum, long pageSize, String status, String channel,
                                                       String templateCode, String keyword) {
        Page<NotificationMessage> p = Page.of(pageNum, pageSize);
        LambdaQueryWrapper<NotificationMessage> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(NotificationMessage::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (channel != null && !channel.isBlank()) {
            qw.eq(NotificationMessage::getChannel, channel.trim().toUpperCase(Locale.ROOT));
        }
        if (templateCode != null && !templateCode.isBlank()) {
            qw.eq(NotificationMessage::getTemplateCode, templateCode.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.and(w -> w.like(NotificationMessage::getMessageNo, keyword.trim())
                    .or().like(NotificationMessage::getReceiverAddr, keyword.trim()));
        }
        qw.orderByDesc(NotificationMessage::getId);
        Page<NotificationMessage> res = messageMapper.selectPage(p, qw);
        List<NotificationDtos.MessageVO> records = res.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(records, res.getTotal(), pageNum, pageSize);
    }

    @Override
    public NotificationDtos.MessageVO getDetail(Long id) {
        NotificationMessage msg = id == null ? null : messageMapper.selectById(id);
        if (msg == null) {
            throw new NotificationException(NotificationErrorCode.MESSAGE_NOT_FOUND);
        }
        return toVO(msg);
    }

    @Override
    @Transactional
    public NotificationDtos.MessageVO retry(Long id) {
        NotificationMessage msg = id == null ? null : messageMapper.selectById(id);
        if (msg == null) {
            throw new NotificationException(NotificationErrorCode.MESSAGE_NOT_FOUND);
        }
        if (!ST_RETRYING.equals(msg.getStatus()) && !ST_DEAD.equals(msg.getStatus())) {
            throw new NotificationException(NotificationErrorCode.MESSAGE_STATE_INVALID);
        }
        msg.setRetryCount(0);
        msg.setLastError(null);
        msg.setNextRetryAt(null);
        attemptSend(msg, parseVars(msg.getPayloadJson()), LocalDateTime.now());
        return toVO(msg);
    }

    @Override
    @Transactional
    public int retryDue() {
        LocalDateTime now = LocalDateTime.now();
        List<NotificationMessage> due = messageMapper.selectDueRetrying(now, 100);
        if (due == null || due.isEmpty()) {
            return 0;
        }
        int processed = 0;
        Long saved = TenantContext.get();
        try {
            for (NotificationMessage row : due) {
                try {
                    TenantContext.set(row.getTenantId());
                    NotificationMessage fresh = messageMapper.selectById(row.getId());
                    if (fresh == null || !ST_RETRYING.equals(fresh.getStatus())) {
                        continue;
                    }
                    attemptSend(fresh, parseVars(fresh.getPayloadJson()), now);
                    processed++;
                } catch (Exception ex) {
                    log.warn("通知重试单行失败: id={} reason={}", row.getId(), ex.getMessage());
                }
            }
        } finally {
            if (saved == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(saved);
            }
        }
        return processed;
    }

    /** 立即发送一条消息：SENDING → SENT / RETRYING / DEAD，写 send_log 并发事件. */
    private void attemptSend(NotificationMessage msg, Map<String, Object> vars, LocalDateTime now) {
        msg.setStatus(ST_SENDING);
        messageMapper.updateById(msg);

        boolean ok;
        String error = null;
        if (CH_IN_APP.equals(msg.getChannel())) {
            ok = true;
        } else {
            ChannelProvider provider = providerMap().get(msg.getChannel());
            if (provider == null) {
                ok = false;
                error = "渠道提供者未配置: " + msg.getChannel();
            } else {
                ChannelProvider.SendResult res;
                try {
                    res = provider.send(new ChannelProvider.SendRequest(
                            msg.getTemplateCode(), msg.getReceiverAddr(), msg.getSubject(),
                            msg.getContent(), vars));
                } catch (Exception ex) {
                    res = new ChannelProvider.SendResult(false, null,
                            ex.getClass().getSimpleName() + ": " + ex.getMessage());
                }
                ok = res.ok();
                error = res.error();
            }
        }
        writeSendLog(msg, ok, error, now);
        if (ok) {
            msg.setStatus(ST_SENT);
            msg.setSentAt(now);
            msg.setNextRetryAt(null);
            msg.setLastError(null);
            messageMapper.updateById(msg);
            eventBus.publish(NotificationEvent.sent(msg.getTenantId(), msg.getId(), msg.getChannel(),
                    msg.getTemplateCode(), msg.getReceiverAddr(), msg.getReceiverUserId()));
            return;
        }
        int retryCount = (msg.getRetryCount() == null ? 0 : msg.getRetryCount()) + 1;
        String err = truncate(error == null ? "unknown error" : error, 500);
        msg.setRetryCount(retryCount);
        msg.setLastError(err);
        int maxRetry = msg.getMaxRetry() == null ? 0 : msg.getMaxRetry();
        if (retryCount >= maxRetry) {
            msg.setStatus(ST_DEAD);
            msg.setNextRetryAt(null);
            messageMapper.updateById(msg);
            eventBus.publish(NotificationEvent.dead(msg.getTenantId(), msg.getId(), msg.getChannel(),
                    msg.getTemplateCode(), msg.getReceiverAddr(), msg.getReceiverUserId(), retryCount, err));
        } else {
            msg.setStatus(ST_RETRYING);
            msg.setNextRetryAt(now.plusSeconds(backoff(retryCount)));
            messageMapper.updateById(msg);
            eventBus.publish(NotificationEvent.failed(msg.getTenantId(), msg.getId(), msg.getChannel(),
                    msg.getTemplateCode(), msg.getReceiverAddr(), msg.getReceiverUserId(), retryCount, err));
        }
    }

    private void writeSendLog(NotificationMessage msg, boolean ok, String error, LocalDateTime now) {
        try {
            NotificationSendLog logRow = new NotificationSendLog();
            logRow.setTemplateCode(msg.getTemplateCode());
            logRow.setChannel(msg.getChannel());
            logRow.setReceiver(msg.getReceiverAddr());
            logRow.setPayload(msg.getContent());
            logRow.setStatus(ok ? 1 : 0);
            logRow.setErrorMsg(truncate(error, 1000));
            logRow.setTenantId(msg.getTenantId());
            logRow.setCreatedAt(now);
            sendLogMapper.insert(logRow);
        } catch (Exception ex) {
            log.warn("写通知发送日志失败: messageId={} reason={}", msg.getId(), ex.getMessage());
        }
    }

    private long backoff(int retryCount) {
        List<Long> table = props.getBackoffSeconds();
        if (table == null || table.isEmpty()) {
            return 60L;
        }
        int idx = Math.min(Math.max(retryCount - 1, 0), table.size() - 1);
        return table.get(idx);
    }

    private NotificationTemplate findTemplate(Long tenantId, String code, String channel, String locale) {
        List<NotificationTemplate> rows = templateMapper.selectList(new LambdaQueryWrapper<NotificationTemplate>()
                .eq(NotificationTemplate::getTenantId, tenantId)
                .eq(NotificationTemplate::getCode, code)
                .eq(NotificationTemplate::getChannel, channel));
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        String loc = (locale == null || locale.isBlank()) ? props.getDefaultLocale() : locale;
        String def = props.getDefaultLocale();
        return rows.stream().filter(t -> loc.equals(t.getLocale())).findFirst()
                .or(() -> rows.stream().filter(t -> def.equals(t.getLocale())).findFirst())
                .or(() -> rows.stream().filter(t -> "zh-CN".equals(t.getLocale())).findFirst())
                .orElse(rows.get(0));
    }

    private boolean isUnsubscribed(Long tenantId, String channel, String addr) {
        Long n = unsubscribeMapper.selectCount(new LambdaQueryWrapper<NotificationUnsubscribe>()
                .eq(NotificationUnsubscribe::getTenantId, tenantId)
                .eq(NotificationUnsubscribe::getChannel, channel)
                .eq(NotificationUnsubscribe::getReceiverAddr, addr));
        return n != null && n > 0;
    }

    private boolean isDuplicate(Long tenantId, String dedupKey, LocalDateTime now) {
        LocalDateTime since = now.minusHours(Math.max(1, props.getDedupWindowHours()));
        Long n = messageMapper.selectCount(new LambdaQueryWrapper<NotificationMessage>()
                .eq(NotificationMessage::getTenantId, tenantId)
                .eq(NotificationMessage::getDedupKey, dedupKey)
                .ge(NotificationMessage::getCreatedAt, since)
                .notIn(NotificationMessage::getStatus, ST_DEAD, "SKIPPED"));
        return n != null && n > 0;
    }

    private long countToday(Long tenantId, String channel, LocalDateTime dayStart) {
        Long n = messageMapper.selectCount(new LambdaQueryWrapper<NotificationMessage>()
                .eq(NotificationMessage::getTenantId, tenantId)
                .eq(NotificationMessage::getChannel, channel)
                .ge(NotificationMessage::getCreatedAt, dayStart));
        return n == null ? 0L : n;
    }

    private String render(String tpl, Map<String, Object> vars) {
        if (tpl == null) {
            return null;
        }
        if (vars == null || vars.isEmpty()) {
            return tpl;
        }
        String r = tpl;
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            r = r.replace("${" + e.getKey() + "}", e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        if (r.contains("${")) {
            log.warn("通知模板存在未填充变量: template={} content={}", tpl, r);
        }
        return r;
    }

    private Map<String, Object> parseVars(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return Map.of();
        }
        try {
            return JSONUtil.parseObj(payloadJson);
        } catch (Exception ex) {
            log.warn("通知变量 JSON 解析失败: {}", ex.getMessage());
            return Map.of();
        }
    }

    public NotificationDtos.MessageVO toVO(NotificationMessage msg) {
        NotificationDtos.MessageVO vo = new NotificationDtos.MessageVO();
        BeanUtils.copyProperties(msg, vo);
        return vo;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
