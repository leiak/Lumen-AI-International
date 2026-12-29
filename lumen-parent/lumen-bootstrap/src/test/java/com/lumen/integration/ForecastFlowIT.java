package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.forecast.ForecastErrorCode;
import com.lumen.forecast.ForecastException;
import com.lumen.forecast.dto.ForecastDtos;
import com.lumen.forecast.service.ForecastRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 4.55 — 需求预测端到端 IT（真实库 + 真实 outbox）：执行 / 预警 / 校准 / 失败无实际值.
 */
@DisplayName("Forecast Flow IT (4.55)")
@TestPropertySource(properties = "lumen.outbox.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ForecastFlowIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long CUST_A = 955301L;
    private static final long CUST_B = 955302L;
    private static final long ORIGIN = 955401L;
    private static final long DEST = 955402L;
    private static final String ORDER_PREFIX = "FC-IT-" + UUID.randomUUID().toString().substring(0, 8) + "-";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper om;
    @Autowired private ForecastRunService forecastRunService;

    private long baselineOutboxId;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        cleanup();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    @Test
    @DisplayName("GLOBAL 月度预测：3 期历史(剔除 CANCELLED/VOID)→2 期预测→outbox→无实际校准被拒→补实际后校准+MAPE")
    void forecastGlobalRunLifecycleAndCalibration() throws Exception {
        seedOrder("1", CUST_A, "100.000", "CONFIRMED", LocalDateTime.of(2026, 10, 10, 10, 0));
        seedOrder("2", CUST_A, "500.000", "CANCELLED", LocalDateTime.of(2026, 10, 11, 10, 0));
        seedOrder("3", CUST_A, "200.000", "CONFIRMED", LocalDateTime.of(2026, 11, 15, 10, 0));
        seedOrder("4", CUST_A, "300.000", "CONFIRMED", LocalDateTime.of(2026, 12, 5, 9, 0));
        seedOrder("5", CUST_A, "999.000", "VOID", LocalDateTime.of(2026, 12, 6, 9, 0));

        ForecastDtos.CreateRunRequest req = baseReq();
        req.setRemark("月度货量预测");
        ForecastDtos.RunVO created = forecastRunService.create(req);
        assertThat(created.getStatus()).isEqualTo("PENDING");
        assertThat(created.getRunNo()).startsWith("FC");
        assertThat(created.getTenantId()).isEqualTo(TENANT);

        ForecastDtos.RunVO executed = forecastRunService.execute(created.getId());
        assertThat(executed.getStatus()).isEqualTo("COMPLETED");
        assertThat(executed.getStartedAt()).isNotNull();
        assertThat(executed.getCompletedAt()).isNotNull();
        assertThat(executed.getItems()).hasSize(2);

        ForecastDtos.ItemVO first = executed.getItems().get(0);
        assertThat(first.getPeriodIndex()).isEqualTo(1);
        assertThat(first.getPeriodStart()).isEqualTo(java.time.LocalDate.of(2027, 1, 1));
        assertThat(first.getPeriodEnd()).isEqualTo(java.time.LocalDate.of(2027, 1, 31));
        assertThat(first.getForecastQty()).isEqualByComparingTo("200.0000");
        assertThat(first.getLowerBound()).isEqualByComparingTo("65.6863");
        assertThat(first.getUpperBound()).isEqualByComparingTo("334.3137");
        assertThat(first.getAlertFlag()).isFalse();
        assertThat(first.getActualQty()).isNull();
        ForecastDtos.ItemVO second = executed.getItems().get(1);
        assertThat(second.getPeriodIndex()).isEqualTo(2);
        assertThat(second.getPeriodStart()).isEqualTo(java.time.LocalDate.of(2027, 2, 1));
        assertThat(second.getPeriodEnd()).isEqualTo(java.time.LocalDate.of(2027, 2, 28));
        assertThat(second.getForecastQty()).isEqualByComparingTo("200.0000");

        awaitOutboxSettled(1);
        assertThat(outboxCount("forecast.completed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("forecast.completed", "DEAD_LETTER")).isZero();
        JsonNode completed = payload("forecast.completed");
        assertThat(completed.get("runId").asLong()).isEqualTo(created.getId());
        assertThat(completed.get("tenantId").asLong()).isEqualTo(TENANT);
        assertThat(completed.get("itemCount").asInt()).isEqualTo(2);
        assertThat(completed.get("alertCount").asInt()).isZero();
        assertThat(completed.get("totalForecastQty").decimalValue()).isEqualByComparingTo("400.0000");

        // 预测期尚无订单 → 校准被拒（RUN_NO_ACTUAL），状态仍 COMPLETED
        assertThatThrownBy(() -> forecastRunService.recalibrate(created.getId()))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.RUN_NO_ACTUAL));
        assertThat(forecastRunService.getDetail(created.getId()).getStatus()).isEqualTo("COMPLETED");

        // 补 2027-01 实际 100（90+10），2027-02 无订单
        seedOrder("6", CUST_A, "90.000", "CONFIRMED", LocalDateTime.of(2027, 1, 10, 10, 0));
        seedOrder("7", CUST_A, "10.000", "CONFIRMED", LocalDateTime.of(2027, 1, 20, 10, 0));

        ForecastDtos.RunVO calibrated = forecastRunService.recalibrate(created.getId());
        assertThat(calibrated.getStatus()).isEqualTo("RECALIBRATED");
        assertThat(calibrated.getRecalibratedAt()).isNotNull();
        assertThat(calibrated.getMape()).isEqualByComparingTo("100.0000");
        ForecastDtos.ItemVO c1 = calibrated.getItems().get(0);
        ForecastDtos.ItemVO c2 = calibrated.getItems().get(1);
        assertThat(c1.getActualQty()).isEqualByComparingTo("100.0000");
        assertThat(c1.getAbsError()).isEqualByComparingTo("100.0000");
        assertThat(c2.getActualQty()).isEqualByComparingTo("0.0000");
        assertThat(c2.getAbsError()).isEqualByComparingTo("200.0000");

        awaitOutboxSettled(2);
        assertThat(outboxCount("forecast.recalibrated", "DONE")).isEqualTo(1);
        assertThat(outboxCount("forecast.recalibrated", "DEAD_LETTER")).isZero();
        JsonNode recal = payload("forecast.recalibrated");
        assertThat(recal.get("runId").asLong()).isEqualTo(created.getId());
        assertThat(recal.get("itemCount").asInt()).isEqualTo(2);
        assertThat(recal.get("mape").decimalValue()).isEqualByComparingTo("100.0000");

        // 已校准后不可再次校准 / 不可再次执行
        assertThatThrownBy(() -> forecastRunService.recalibrate(created.getId()))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.RUN_STATE_INVALID));
        assertThatThrownBy(() -> forecastRunService.execute(created.getId()))
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode())
                        .isEqualTo(ForecastErrorCode.RUN_STATE_INVALID));
    }

    @Test
    @DisplayName("CUSTOMER 维度 + 阈值：只统计该客户，预测超阈值 → alertFlag=true + demand.alert/DONE 无死信")
    void customerDimensionTriggersDemandAlert() throws Exception {
        seedOrder("B1", CUST_B, "400.000", "CONFIRMED", LocalDateTime.of(2026, 10, 8, 10, 0));
        seedOrder("B2", CUST_B, "400.000", "CONFIRMED", LocalDateTime.of(2026, 11, 8, 10, 0));
        seedOrder("B3", CUST_B, "400.000", "CONFIRMED", LocalDateTime.of(2026, 12, 8, 10, 0));
        seedOrder("A1", CUST_A, "999.000", "CONFIRMED", LocalDateTime.of(2026, 10, 9, 10, 0));

        ForecastDtos.CreateRunRequest req = baseReq();
        req.setDimensionType("CUSTOMER");
        req.setDimensionKey(String.valueOf(CUST_B));
        req.setAlertThreshold(new BigDecimal("399.99"));
        ForecastDtos.RunVO created = forecastRunService.create(req);
        assertThat(created.getDimensionKey()).isEqualTo(String.valueOf(CUST_B));

        ForecastDtos.RunVO executed = forecastRunService.execute(created.getId());
        assertThat(executed.getStatus()).isEqualTo("COMPLETED");
        assertThat(executed.getItems()).hasSize(2);
        assertThat(executed.getItems()).allMatch(i -> Boolean.TRUE.equals(i.getAlertFlag()));
        assertThat(executed.getItems().get(0).getForecastQty()).isEqualByComparingTo("400.0000");
        assertThat(executed.getItems().get(0).getLowerBound()).isEqualByComparingTo("400.0000");
        assertThat(executed.getItems().get(0).getUpperBound()).isEqualByComparingTo("400.0000");

        awaitOutboxSettled(2);
        assertThat(outboxCount("forecast.completed", "DONE")).isEqualTo(1);
        assertThat(outboxCount("demand.alert", "DONE")).isEqualTo(1);
        assertThat(outboxCount("demand.alert", "DEAD_LETTER")).isZero();
        JsonNode completed = payload("forecast.completed");
        assertThat(completed.get("alertCount").asInt()).isEqualTo(2);
        JsonNode alert = payload("demand.alert");
        assertThat(alert.get("runId").asLong()).isEqualTo(created.getId());
        assertThat(alert.get("alertCount").asInt()).isEqualTo(2);
        assertThat(alert.get("maxForecastQty").decimalValue()).isEqualByComparingTo("400.0000");
        assertThat(alert.get("threshold").decimalValue()).isEqualByComparingTo("399.99");
    }

    // ---------------------------------------------------------------- helpers

    private ForecastDtos.CreateRunRequest baseReq() {
        ForecastDtos.CreateRunRequest req = new ForecastDtos.CreateRunRequest();
        req.setDimensionType("GLOBAL");
        req.setGranularity("MONTH");
        req.setLookbackPeriods(3);
        req.setHorizonPeriods(2);
        req.setConfidencePct(90);
        req.setAsOfDate(java.time.LocalDate.of(2027, 1, 15));
        return req;
    }

    private void seedOrder(String tag, long customerId, String weightKg, String status,
                           LocalDateTime createdAt) {
        jdbc.update("INSERT INTO t_order (tenant_id, order_no, business_type, customer_id, "
                        + "trade_direction, incoterms, service_type, origin_port_id, dest_port_id, "
                        + "total_weight_kg, order_status, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                TENANT, ORDER_PREFIX + tag, "OCEAN_FCL", customerId, "EXPORT", "FOB", "D2D",
                ORIGIN, DEST, new BigDecimal(weightKg), status, createdAt);
    }

    private long outboxCount(String eventType, String status) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_event_outbox WHERE id>? AND event_type=? AND status=?",
                Long.class, baselineOutboxId, eventType, status);
        return n == null ? 0L : n;
    }

    private JsonNode payload(String eventType) throws Exception {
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

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_forecast_item WHERE run_id IN "
                + "(SELECT id FROM t_forecast_run WHERE tenant_id=?)", TENANT);
        jdbc.update("DELETE FROM t_forecast_run WHERE tenant_id=?", TENANT);
        jdbc.update("DELETE FROM t_order WHERE order_no LIKE CONCAT(?, '%')", ORDER_PREFIX);
    }
}
