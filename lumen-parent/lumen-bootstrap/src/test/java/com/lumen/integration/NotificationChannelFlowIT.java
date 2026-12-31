package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.notification.channel.ChannelProvider;
import com.lumen.notification.dto.NotificationDtos;
import com.lumen.notification.service.NotificationMessageService;
import com.lumen.order.event.OrderStateChangedEvent;
import com.lumen.tracking.event.TrackingEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 4.57 — 通知业务事件端到端 IT（真实库 + 真实 outbox）：
 * 订单状态事件 → 站内信+邮件；异常升级 → 站内信+邮件+短信+内部邮箱；邮件失败 → RETRYING → 手工重试成功.
 */
@DisplayName("Notification Channel Flow IT (4.57)")
@TestPropertySource(properties = {
        "lumen.outbox.enabled=true",
        "lumen.notification.internal-emails=ops@lumen.test"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NotificationChannelFlowIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUSTOMER_ID = 957001L;
    private static final long USER_ID = 957002L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String EMAIL = "ntf-flow-" + RUN + "@example.com";
    private static final String PHONE = "139" + String.format("%08d", Math.abs(RUN.hashCode()) % 100_000_000);
    private static final String USERNAME = "ntf_flow_" + RUN;
    private static final String CUSTOMER_CODE = "NTF-C-" + RUN;
    private static final String ORDER_PREFIX = "NTF-FLOW-" + RUN + "-";
    private static final String INTERNAL = "ops@lumen.test";

    private static final String TPL_ORDER = "ORDER_STATUS";
    private static final String TPL_ESCALATED = "EXCEPTION_ESCALATED";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private EventBus eventBus;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private NotificationMessageService messageService;

    @MockBean(name = "mockEmailProvider")
    private ChannelProvider mockEmailProvider;

    private long baselineOutboxId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
        seedFixture();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
        when(mockEmailProvider.channel()).thenReturn("EMAIL");
        when(mockEmailProvider.send(any(ChannelProvider.SendRequest.class)))
                .thenReturn(new ChannelProvider.SendResult(true, "mock-email", null));
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    @Test
    @DisplayName("订单状态事件(CONFIRMED) → 站内信+邮件 SENT、模板渲染、sent 事件 DONE；重放同事件去重不重复")
    void orderStateChanged_notifiesAndDedupsReplay() throws Exception {
        long orderId = seedOrder("1");
        String orderNo = ORDER_PREFIX + "1";
        OrderStateChangedEvent event = new OrderStateChangedEvent(
                TENANT, orderId, orderNo, "DRAFT", "CONFIRMED", "confirm", null, CUSTOMER_ID,
                new BigDecimal("100.000"), null, null, null, "CNY", null);
        publish(event);

        awaitOutboxSettled(3);
        String eventIdInPayload = latestPayload("order.state.changed").get("eventId").asText();

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id AS id, message_no AS message_no, template_code AS template_code, channel AS channel, "
                        + "locale AS locale, receiver_user_id AS receiver_user_id, receiver_customer_id AS receiver_customer_id, "
                        + "receiver_addr AS receiver_addr, biz_type AS biz_type, biz_id AS biz_id, event_key AS event_key, "
                        + "subject AS subject, content AS content, payload_json AS payload_json, dedup_key AS dedup_key, "
                        + "status AS status, retry_count AS retry_count, max_retry AS max_retry, sent_at AS sent_at "
                        + "FROM t_notification_message WHERE tenant_id=? AND template_code=? AND receiver_addr IN (?, ?)",
                TENANT, TPL_ORDER, EMAIL, "user:" + USER_ID);
        assertThat(rows).hasSize(2);

        Map<String, Object> emailRow = rows.stream().filter(r -> "EMAIL".equals(r.get("channel"))).findFirst().orElseThrow();
        Map<String, Object> inAppRow = rows.stream().filter(r -> "IN_APP".equals(r.get("channel"))).findFirst().orElseThrow();

        for (Map<String, Object> row : rows) {
            assertThat(row.get("status")).isEqualTo("SENT");
            assertThat(row.get("template_code")).isEqualTo(TPL_ORDER);
            assertThat(row.get("locale")).isEqualTo("zh-CN");
            assertThat(row.get("receiver_user_id")).isEqualTo(USER_ID);
            assertThat(row.get("receiver_customer_id")).isEqualTo(CUSTOMER_ID);
            assertThat(row.get("biz_type")).isEqualTo("ORDER");
            assertThat(((Number) row.get("biz_id")).longValue()).isEqualTo(orderId);
            assertThat(row.get("event_key")).isEqualTo("order.state.changed");
            assertThat(row.get("subject")).isEqualTo("委托单 " + orderNo + " 状态更新：CONFIRMED");
            assertThat((String) row.get("content")).contains(orderNo).contains("DRAFT").contains("CONFIRMED").contains("confirm");
            assertThat((String) row.get("payload_json")).contains(orderNo);
            assertThat(((Number) row.get("retry_count")).intValue()).isZero();
            assertThat(((Number) row.get("max_retry")).intValue()).isEqualTo(3);
            assertThat(row.get("sent_at")).isNotNull();
            assertThat((String) row.get("message_no")).startsWith("NTF");
        }
        assertThat(emailRow.get("receiver_addr")).isEqualTo(EMAIL);
        assertThat(emailRow.get("dedup_key")).isEqualTo(TENANT + ":" + eventIdInPayload + ":ORDER_STATUS:EMAIL:" + EMAIL);
        assertThat(inAppRow.get("receiver_addr")).isEqualTo("user:" + USER_ID);
        assertThat(inAppRow.get("dedup_key")).isEqualTo(TENANT + ":" + eventIdInPayload + ":ORDER_STATUS:IN_APP:user:" + USER_ID);

        assertThat(outboxCount("order.state.changed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("notification.message.sent", "DONE")).isEqualTo(2);
        assertThat(outboxCount("notification.message.sent", "DEAD_LETTER")).isZero();
        assertThat(outboxCount("order.state.changed", "DEAD_LETTER")).isZero();

        JsonNode sent = latestPayload("notification.message.sent");
        assertThat(sent.get("aggregateType").asText()).isEqualTo("NOTIFICATION_MESSAGE");
        assertThat(sent.get("tenantId").asLong()).isEqualTo(TENANT);
        assertThat(sent.get("templateCode").asText()).isEqualTo(TPL_ORDER);
        assertThat(sent.get("channel").asText()).isIn("EMAIL", "IN_APP");
        String sentMessageId = sent.get("messageId").asText();
        assertThat(rows.stream().map(r -> String.valueOf(((Number) r.get("id")).longValue())))
                .contains(sentMessageId);

        // --- 重放同一条 outbox 行（同 eventId payload）：去重命中，不新建消息、不新增 sent 事件 ---
        Map<String, Object> orderOutbox = jdbc.queryForMap(
                "SELECT id AS id FROM t_event_outbox WHERE id>? AND event_type='order.state.changed' ORDER BY id DESC LIMIT 1",
                baselineOutboxId);
        long outboxId = ((Number) orderOutbox.get("id")).longValue();
        jdbc.update("UPDATE t_event_outbox SET status='PENDING', updated_at = DATE_SUB(updated_at, INTERVAL 60 SECOND) "
                + "WHERE id=?", outboxId);
        awaitOutboxRowDone(outboxId);

        Integer msgCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_notification_message WHERE tenant_id=? AND template_code=? "
                        + "AND receiver_addr IN (?, ?)", Integer.class, TENANT, TPL_ORDER, EMAIL, "user:" + USER_ID);
        assertThat(msgCount).isEqualTo(2);
        assertThat(outboxCount("notification.message.sent", "DONE")).isEqualTo(2);
        assertThat(outboxCount("order.state.changed", "DONE")).isEqualTo(1);
    }

    @Test
    @DisplayName("异常升级事件 → 站内信+邮件+短信+内部邮箱 4 条 SENT，事件全部 DONE 无死信")
    void exceptionEscalated_notifiesAllChannelsAndInternalEmail() throws Exception {
        long orderId = seedOrder("2");
        String orderNo = ORDER_PREFIX + "2";
        TrackingEvent event = TrackingEvent.of(TrackingEvent.EXCEPTION_ESCALATED,
                TENANT, 957099L, orderId, "SHIPPED", "SLA 超时");
        publish(event);

        awaitOutboxSettled(5);

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT channel AS channel, receiver_addr AS receiver_addr, receiver_user_id AS receiver_user_id, "
                        + "subject AS subject, content AS content, status AS status, template_code AS template_code "
                        + "FROM t_notification_message WHERE tenant_id=? AND template_code=? "
                        + "AND receiver_addr IN (?, ?, ?, ?)",
                TENANT, TPL_ESCALATED, EMAIL, PHONE, "user:" + USER_ID, INTERNAL);
        assertThat(rows).hasSize(4);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("status")).isEqualTo("SENT");
            assertThat(r.get("template_code")).isEqualTo(TPL_ESCALATED);
        });
        assertThat(rows).extracting(r -> r.get("channel") + "|" + r.get("receiver_addr"))
                .containsExactlyInAnyOrder(
                        "IN_APP|user:" + USER_ID,
                        "EMAIL|" + EMAIL,
                        "SMS|" + PHONE,
                        "EMAIL|" + INTERNAL);

        Map<String, Object> smsRow = rows.stream().filter(r -> "SMS".equals(r.get("channel"))).findFirst().orElseThrow();
        assertThat(smsRow.get("subject")).isEqualTo("运输异常升级");
        assertThat((String) smsRow.get("content")).contains(orderNo).contains("SLA 超时");

        Map<String, Object> internalRow = rows.stream().filter(r -> INTERNAL.equals(r.get("receiver_addr"))).findFirst().orElseThrow();
        assertThat(internalRow.get("channel")).isEqualTo("EMAIL");
        assertThat(internalRow.get("receiver_user_id")).isNull();
        assertThat((String) internalRow.get("content")).contains("SLA 超时");

        assertThat(outboxCount("tracking.exception_escalated", "DONE")).isEqualTo(1);
        assertThat(outboxCount("notification.message.sent", "DONE")).isEqualTo(4);
        assertThat(outboxCount("notification.message.sent", "DEAD_LETTER")).isZero();
        assertThat(outboxCount("tracking.exception_escalated", "DEAD_LETTER")).isZero();
    }

    @Test
    @DisplayName("邮件渠道失败 → 邮件 RETRYING(retry_count=1/next_retry_at/last_error) + failed 事件；恢复后手工重试 SENT")
    void emailFailure_goesRetrying_thenManualRetrySucceeds() throws Exception {
        when(mockEmailProvider.send(any(ChannelProvider.SendRequest.class)))
                .thenReturn(new ChannelProvider.SendResult(false, null, "smtp 421 simulated"));

        long orderId = seedOrder("3");
        String orderNo = ORDER_PREFIX + "3";
        OrderStateChangedEvent event = new OrderStateChangedEvent(
                TENANT, orderId, orderNo, "IN_OPERATION", "DELIVERED", "deliver", null, CUSTOMER_ID,
                new BigDecimal("100.000"), null, null, null, "CNY", null);
        publish(event);

        awaitOutboxSettled(3);

        Map<String, Object> emailRow = jdbc.queryForMap(
                "SELECT id AS id, status AS status, retry_count AS retry_count, max_retry AS max_retry, "
                        + "next_retry_at AS next_retry_at, last_error AS last_error, sent_at AS sent_at "
                        + "FROM t_notification_message WHERE tenant_id=? AND template_code=? AND channel='EMAIL' "
                        + "AND receiver_addr=?",
                TENANT, TPL_ORDER, EMAIL);
        long emailMsgId = ((Number) emailRow.get("id")).longValue();
        assertThat(emailRow.get("status")).isEqualTo("RETRYING");
        assertThat(((Number) emailRow.get("retry_count")).intValue()).isEqualTo(1);
        assertThat(((Number) emailRow.get("max_retry")).intValue()).isEqualTo(3);
        assertThat(emailRow.get("next_retry_at")).isNotNull();
        assertThat((String) emailRow.get("last_error")).contains("smtp 421");
        assertThat(emailRow.get("sent_at")).isNull();

        Map<String, Object> inAppRow = jdbc.queryForMap(
                "SELECT status AS status FROM t_notification_message WHERE tenant_id=? AND template_code=? "
                        + "AND channel='IN_APP' AND receiver_addr=?",
                TENANT, TPL_ORDER, "user:" + USER_ID);
        assertThat(inAppRow.get("status")).isEqualTo("SENT");

        assertThat(outboxCount("notification.message.sent", "DONE")).isEqualTo(1);
        assertThat(outboxCount("notification.message.failed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("notification.message.dead", "DONE")).isZero();
        assertThat(outboxCount("notification.message.failed", "DEAD_LETTER")).isZero();

        JsonNode failed = latestPayload("notification.message.failed");
        assertThat(failed.get("aggregateType").asText()).isEqualTo("NOTIFICATION_MESSAGE");
        assertThat(failed.get("messageId").asLong()).isEqualTo(emailMsgId);
        assertThat(failed.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(failed.get("retryCount").asInt()).isEqualTo(1);
        assertThat(failed.get("error").asText()).contains("smtp 421");

        // 渠道恢复后管理端手工重试 → SENT
        when(mockEmailProvider.send(any(ChannelProvider.SendRequest.class)))
                .thenReturn(new ChannelProvider.SendResult(true, "mock-email", null));
        NotificationDtos.MessageVO retried = messageService.retry(emailMsgId);
        assertThat(retried.getStatus()).isEqualTo("SENT");
        assertThat(retried.getRetryCount()).isZero();
        assertThat(retried.getLastError()).isNull();
        assertThat(retried.getSentAt()).isNotNull();

        Map<String, Object> afterRetry = jdbc.queryForMap(
                "SELECT status AS status, retry_count AS retry_count, last_error AS last_error, "
                        + "next_retry_at AS next_retry_at, sent_at AS sent_at "
                        + "FROM t_notification_message WHERE id=?",
                emailMsgId);
        assertThat(afterRetry.get("status")).isEqualTo("SENT");
        assertThat(((Number) afterRetry.get("retry_count")).intValue()).isZero();
        assertThat(afterRetry.get("last_error")).isNull();
        assertThat(afterRetry.get("next_retry_at")).isNull();
        assertThat(afterRetry.get("sent_at")).isNotNull();

        awaitOutboxSettled(4);
        assertThat(outboxCount("notification.message.sent", "DONE")).isEqualTo(2);
        assertThat(outboxCount("notification.message.failed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("notification.message.dead", "DONE")).isZero();
    }

    // ---------------------------------------------------------------- helpers

    private void publish(com.lumen.extension.outbox.DomainEvent event) {
        new TransactionTemplate(txManager).executeWithoutResult(s -> eventBus.publish(event));
    }

    private void seedFixture() {
        jdbc.update("INSERT INTO wms_customer (id, tenant_id, code, name, deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, 1, NOW(), NOW())",
                CUSTOMER_ID, TENANT, CUSTOMER_CODE, "通知 IT 客户");
        jdbc.update("INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, email, phone, "
                        + "status, version, deleted, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
                USER_ID, TENANT, USERNAME, "x", "通知 IT 用户", EMAIL, PHONE);
        jdbc.update("INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                        + "deleted, version, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 1, 0, 1, NOW(), NOW())",
                957003L, TENANT, USER_ID, CUSTOMER_ID);
    }

    private long seedOrder(String tag) {
        String orderNo = ORDER_PREFIX + tag;
        jdbc.update("INSERT INTO t_order (tenant_id, order_no, business_type, customer_id, sales_id, "
                        + "trade_direction, incoterms, service_type, origin_port_id, dest_port_id, "
                        + "total_weight_kg, settlement_currency, order_status, created_at) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))",
                TENANT, orderNo, "OCEAN_FCL", CUSTOMER_ID, 77L, "EXPORT", "FOB", "D2D",
                957401L, 957402L, new BigDecimal("100.000"), "CNY", "CONFIRMED");
        Long id = jdbc.queryForObject("SELECT id FROM t_order WHERE order_no=?", Long.class, orderNo);
        assertThat(id).isNotNull();
        return id;
    }

    private long outboxCount(String eventType, String status) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=? AND status=?",
                Long.class, baselineOutboxId, eventType, status);
        return n == null ? 0L : n;
    }

    private JsonNode latestPayload(String eventType) throws Exception {
        String raw = jdbc.queryForObject(
                "SELECT payload FROM t_event_outbox WHERE id>? AND event_type=? ORDER BY id DESC LIMIT 1",
                String.class, baselineOutboxId, eventType);
        return om.readTree(raw);
    }

    private void awaitOutboxSettled(int minEvents) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE id>?", Long.class, baselineOutboxId);
            Long pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND status IN ('PENDING','PROCESSING')",
                    Long.class, baselineOutboxId);
            if (total != null && total >= minEvents && (pending == null || pending == 0)) {
                return;
            }
            sleep();
        }
        throw new AssertionError("45s 内 outbox 未派发完成 (minEvents=" + minEvents + ")");
    }

    private void awaitOutboxRowDone(long outboxId) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            String status = jdbc.queryForObject(
                    "SELECT status FROM t_event_outbox WHERE id=?", String.class, outboxId);
            if ("DONE".equals(status)) {
                return;
            }
            sleep();
        }
        throw new AssertionError("45s 内 outbox 重放行未派发完成 (id=" + outboxId + ")");
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_notification_message WHERE tenant_id=? AND receiver_addr IN (?, ?, ?, ?)",
                TENANT, EMAIL, PHONE, "user:" + USER_ID, INTERNAL);
        jdbc.update("DELETE FROM notification_send_log WHERE tenant_id=? AND receiver IN (?, ?, ?, ?)",
                TENANT, EMAIL, PHONE, "user:" + USER_ID, INTERNAL);
        jdbc.update("DELETE FROM t_customer_user_link WHERE id=?", 957003L);
        jdbc.update("DELETE FROM sys_user WHERE id=?", USER_ID);
        jdbc.update("DELETE FROM wms_customer WHERE id=?", CUSTOMER_ID);
        jdbc.update("DELETE FROM t_order WHERE order_no LIKE CONCAT(?, '%')", ORDER_PREFIX);
    }
}
