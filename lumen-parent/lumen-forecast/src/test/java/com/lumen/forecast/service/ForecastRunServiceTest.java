package com.lumen.forecast.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.forecast.ForecastErrorCode;
import com.lumen.forecast.ForecastException;
import com.lumen.forecast.dto.ForecastDtos;
import com.lumen.forecast.entity.ForecastItem;
import com.lumen.forecast.entity.ForecastOrderRow;
import com.lumen.forecast.entity.ForecastRun;
import com.lumen.forecast.event.ForecastEvent;
import com.lumen.forecast.mapper.ForecastItemMapper;
import com.lumen.forecast.mapper.ForecastOrderViewMapper;
import com.lumen.forecast.mapper.ForecastRunMapper;
import com.lumen.forecast.service.impl.ForecastRunServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.55 预测批次服务单测（纯 Mockito）：创建校验 / 执行 / 预警 / 失败 / 校准. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ForecastRunService 预测批次单测")
class ForecastRunServiceTest {

    @Mock private ForecastRunMapper runMapper;
    @Mock private ForecastItemMapper itemMapper;
    @Mock private ForecastOrderViewMapper orderViewMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private EventBus eventBus;

    @InjectMocks private ForecastRunServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    // ------------------------------------------------------------------ helpers

    private static ForecastRun run(String status) {
        ForecastRun r = new ForecastRun();
        r.setId(900L);
        r.setTenantId(1L);
        r.setRunNo("FC20261229-0001");
        r.setForecastType("VOLUME");
        r.setDimensionType("GLOBAL");
        r.setDimensionKey(null);
        r.setGranularity("MONTH");
        r.setLookbackPeriods(3);
        r.setHorizonPeriods(2);
        r.setConfidencePct(90);
        r.setAsOfDate(LocalDate.of(2027, 1, 15));
        r.setStatus(status);
        return r;
    }

    private static ForecastDtos.CreateRunRequest req() {
        ForecastDtos.CreateRunRequest q = new ForecastDtos.CreateRunRequest();
        q.setDimensionType("GLOBAL");
        q.setGranularity("MONTH");
        q.setLookbackPeriods(3);
        q.setHorizonPeriods(2);
        q.setConfidencePct(90);
        q.setAsOfDate(LocalDate.of(2027, 1, 15));
        return q;
    }

    private static ForecastOrderRow order(Long customerId, Long origin, Long dest, String weightKg,
                                          LocalDateTime at) {
        ForecastOrderRow o = new ForecastOrderRow();
        o.setCustomerId(customerId);
        o.setOriginPortId(origin);
        o.setDestPortId(dest);
        o.setTotalWeightKg(new BigDecimal(weightKg));
        o.setCreatedAt(at);
        return o;
    }

    private static ForecastItem item(int idx, String start, String end, String forecast, int alert) {
        ForecastItem it = new ForecastItem();
        it.setId(7000L + idx);
        it.setTenantId(1L);
        it.setRunId(900L);
        it.setPeriodIndex(idx);
        it.setPeriodStart(LocalDate.parse(start));
        it.setPeriodEnd(LocalDate.parse(end));
        it.setForecastQty(new BigDecimal(forecast));
        it.setLowerBound(BigDecimal.ZERO.setScale(4));
        it.setUpperBound(new BigDecimal(forecast));
        it.setAlertFlag(alert);
        return it;
    }

    private static void assertForecastError(Runnable action, ForecastErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ForecastException.class)
                .satisfies(e -> assertThat(((ForecastException) e).getErrorCode()).isEqualTo(expected));
    }

    // ------------------------------------------------------------------ create

    @Test
    @DisplayName("创建：生成 FC 单号 / PENDING / VOLUME / 规范化 CUSTOMER key")
    void createNormalizesCustomerKeyAndPersistsPending() {
        when(numberGenerator.generate("FORECAST_RUN")).thenReturn("FC20261229-0001");
        ForecastDtos.CreateRunRequest q = req();
        q.setDimensionType("CUSTOMER");
        q.setDimensionKey(" 42 ");
        q.setAlertThreshold(new BigDecimal("1000"));
        q.setRemark("月度预测");

        ForecastDtos.RunVO vo = service.create(q);

        assertThat(vo.getRunNo()).isEqualTo("FC20261229-0001");
        assertThat(vo.getStatus()).isEqualTo("PENDING");
        assertThat(vo.getForecastType()).isEqualTo("VOLUME");
        assertThat(vo.getDimensionType()).isEqualTo("CUSTOMER");
        assertThat(vo.getDimensionKey()).isEqualTo("42");
        assertThat(vo.getAlertThreshold()).isEqualByComparingTo("1000");
        assertThat(vo.getAsOfDate()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(vo.getItems()).isEmpty();

        ArgumentCaptor<ForecastRun> cap = ArgumentCaptor.forClass(ForecastRun.class);
        verify(runMapper).insert(cap.capture());
        ForecastRun saved = cap.getValue();
        assertThat(saved.getTenantId()).isEqualTo(1L);
        assertThat(saved.getRunNo()).isEqualTo("FC20261229-0001");
        assertThat(saved.getStatus()).isEqualTo("PENDING");
        assertThat(saved.getDimensionKey()).isEqualTo("42");
        assertThat(saved.getRemark()).isEqualTo("月度预测");
    }

    @Test
    @DisplayName("创建：GLOBAL 忽略 key / ROUTE 规范化 / asOfDate 缺省为当天")
    void createNormalizesGlobalAndRouteKeysAndDefaultsAsOfDate() {
        when(numberGenerator.generate("FORECAST_RUN")).thenReturn("FC20261229-0001");
        ForecastDtos.CreateRunRequest global = req();
        global.setDimensionKey("ignored");
        assertThat(service.create(global).getDimensionKey()).isNull();

        ForecastDtos.CreateRunRequest route = req();
        route.setDimensionType("ROUTE");
        route.setDimensionKey(" 12 - 34 ");
        route.setAsOfDate(null);
        ForecastDtos.RunVO vo = service.create(route);
        assertThat(vo.getDimensionKey()).isEqualTo("12-34");
        assertThat(vo.getAsOfDate()).isEqualTo(LocalDate.now());

        verify(runMapper, times(2)).insert(any(ForecastRun.class));
    }

    @Test
    @DisplayName("创建：维度 / 粒度 / 置信档 / 期数 / 阈值非法均被拒绝")
    void createRejectsInvalidParams() {
        ForecastDtos.CreateRunRequest badDim = req();
        badDim.setDimensionType("REGION");
        assertForecastError(() -> service.create(badDim), ForecastErrorCode.DIMENSION_INVALID);

        for (String key : new String[]{null, "abc", "0", "-5"}) {
            ForecastDtos.CreateRunRequest q = req();
            q.setDimensionType("CUSTOMER");
            q.setDimensionKey(key);
            assertForecastError(() -> service.create(q), ForecastErrorCode.DIMENSION_INVALID);
        }
        for (String key : new String[]{null, "12", "12-34-56", "12-x", "0-5"}) {
            ForecastDtos.CreateRunRequest q = req();
            q.setDimensionType("ROUTE");
            q.setDimensionKey(key);
            assertForecastError(() -> service.create(q), ForecastErrorCode.DIMENSION_INVALID);
        }

        ForecastDtos.CreateRunRequest badGran = req();
        badGran.setGranularity("YEAR");
        assertForecastError(() -> service.create(badGran), ForecastErrorCode.PARAM_INVALID);

        ForecastDtos.CreateRunRequest badConf = req();
        badConf.setConfidencePct(85);
        assertForecastError(() -> service.create(badConf), ForecastErrorCode.PARAM_INVALID);

        ForecastDtos.CreateRunRequest badLookback = req();
        badLookback.setLookbackPeriods(0);
        assertForecastError(() -> service.create(badLookback), ForecastErrorCode.PARAM_INVALID);

        ForecastDtos.CreateRunRequest badHorizon = req();
        badHorizon.setHorizonPeriods(0);
        assertForecastError(() -> service.create(badHorizon), ForecastErrorCode.PARAM_INVALID);

        ForecastDtos.CreateRunRequest badThreshold = req();
        badThreshold.setAlertThreshold(new BigDecimal("-0.0001"));
        assertForecastError(() -> service.create(badThreshold), ForecastErrorCode.PARAM_INVALID);

        assertForecastError(() -> service.create(null), ForecastErrorCode.PARAM_INVALID);

        verify(runMapper, never()).insert(any(ForecastRun.class));
        verifyNoInteractions(numberGenerator, eventBus, itemMapper, orderViewMapper);
    }

    // ------------------------------------------------------------------ page / detail

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    @DisplayName("列表返回分页 VO（不含 items）；详情返回按期间排序的明细与 alertFlag 映射")
    void pageAndDetailReturnRunViews() {
        ForecastRun r = run("COMPLETED");
        Page<ForecastRun> page = new Page<>(1, 20);
        page.setRecords(List.of(r));
        page.setTotal(1);
        when(runMapper.selectPage(any(Page.class), any())).thenReturn(page);

        var res = service.page(1, 20, null, null, "FC");
        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords()).hasSize(1);
        assertThat(res.getRecords().get(0).getRunNo()).isEqualTo("FC20261229-0001");
        assertThat(res.getRecords().get(0).getStatus()).isEqualTo("COMPLETED");
        assertThat(res.getRecords().get(0).getItems()).isNull();

        when(runMapper.selectById(900L)).thenReturn(r);
        when(itemMapper.selectList(any())).thenReturn(List.of(
                item(1, "2027-01-01", "2027-01-31", "100.0000", 1),
                item(2, "2027-02-01", "2027-02-28", "100.0000", 0)));

        ForecastDtos.RunVO detail = service.getDetail(900L);
        assertThat(detail.getItems()).hasSize(2);
        assertThat(detail.getItems().get(0).getPeriodIndex()).isEqualTo(1);
        assertThat(detail.getItems().get(0).getAlertFlag()).isTrue();
        assertThat(detail.getItems().get(0).getPeriodStart()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(detail.getItems().get(1).getAlertFlag()).isFalse();
        assertThat(detail.getItems().get(1).getPeriodEnd()).isEqualTo(LocalDate.of(2027, 2, 28));
    }

    @Test
    @DisplayName("批次不存在 → RUN_NOT_FOUND（详情/执行/校准）")
    void unknownRunThrowsNotFound() {
        when(runMapper.selectById(123L)).thenReturn(null);
        assertForecastError(() -> service.getDetail(123L), ForecastErrorCode.RUN_NOT_FOUND);
        assertForecastError(() -> service.execute(123L), ForecastErrorCode.RUN_NOT_FOUND);
        assertForecastError(() -> service.recalibrate(123L), ForecastErrorCode.RUN_NOT_FOUND);
        assertForecastError(() -> service.execute(null), ForecastErrorCode.RUN_NOT_FOUND);
        verifyNoInteractions(itemMapper, orderViewMapper, eventBus);
    }

    // ------------------------------------------------------------------ execute

    @Test
    @DisplayName("执行：CUSTOMER 维度月度预测 → 缺期补 0、落 2 条明细（区间/期间）、COMPLETED、发 forecast.completed")
    void executeMonthlyCustomerForecastPersistsItemsAndPublishesCompleted() {
        ForecastRun r = run("PENDING");
        r.setDimensionType("CUSTOMER");
        r.setDimensionKey("42");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(1L,
                LocalDateTime.of(2026, 10, 1, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0)))
                .thenReturn(List.of(
                        order(42L, 1L, 2L, "100.000", LocalDateTime.of(2026, 10, 10, 10, 0)),
                        order(99L, 1L, 2L, "500.000", LocalDateTime.of(2026, 10, 11, 10, 0)),
                        order(42L, 1L, 2L, "200.000", LocalDateTime.of(2026, 12, 5, 8, 30))));

        ArgumentCaptor<ForecastItem> itemCap = ArgumentCaptor.forClass(ForecastItem.class);
        doAnswer(inv -> 1).when(itemMapper).insert(itemCap.capture());
        ArgumentCaptor<DomainEvent> eventCap = ArgumentCaptor.forClass(DomainEvent.class);

        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(vo.getCompletedAt()).isNotNull();
        assertThat(vo.getItems()).hasSize(2);
        assertThat(vo.getItems().get(0).getForecastQty()).isEqualByComparingTo("100.0000");
        assertThat(vo.getItems().get(0).getLowerBound()).isEqualByComparingTo("0.0000");
        assertThat(vo.getItems().get(0).getUpperBound()).isEqualByComparingTo("234.3137");
        assertThat(vo.getItems().get(0).getAlertFlag()).isFalse();

        List<ForecastItem> inserted = itemCap.getAllValues();
        assertThat(inserted).hasSize(2);
        ForecastItem first = inserted.get(0);
        assertThat(first.getTenantId()).isEqualTo(1L);
        assertThat(first.getRunId()).isEqualTo(900L);
        assertThat(first.getPeriodIndex()).isEqualTo(1);
        assertThat(first.getPeriodStart()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(first.getPeriodEnd()).isEqualTo(LocalDate.of(2027, 1, 31));
        assertThat(first.getForecastQty()).isEqualByComparingTo("100.0000");
        assertThat(first.getLowerBound()).isEqualByComparingTo("0.0000");
        assertThat(first.getUpperBound()).isEqualByComparingTo("234.3137");
        assertThat(first.getAlertFlag()).isZero();
        ForecastItem second = inserted.get(1);
        assertThat(second.getPeriodIndex()).isEqualTo(2);
        assertThat(second.getPeriodStart()).isEqualTo(LocalDate.of(2027, 2, 1));
        assertThat(second.getPeriodEnd()).isEqualTo(LocalDate.of(2027, 2, 28));

        verify(runMapper, times(2)).updateById(r);
        verify(eventBus).publish(eventCap.capture());
        assertThat(eventCap.getValue()).isInstanceOf(ForecastEvent.Completed.class);
        ForecastEvent.Completed ev = (ForecastEvent.Completed) eventCap.getValue();
        assertThat(ev.tenantId()).isEqualTo(1L);
        assertThat(ev.aggregateId()).isEqualTo("900");
        assertThat(ev.getItemCount()).isEqualTo(2);
        assertThat(ev.getAlertCount()).isZero();
        assertThat(ev.getTotalForecastQty()).isEqualByComparingTo("200.0000");
    }

    @Test
    @DisplayName("执行：预测值 > 阈值 → 明细 alertFlag=1 且额外发 demand.alert")
    void executeFlagsAlertAndPublishesDemandAlertWhenForecastExceedsThreshold() {
        ForecastRun r = run("PENDING");
        r.setAlertThreshold(new BigDecimal("99.99"));
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(eq(1L), any(), any())).thenReturn(List.of(
                order(1L, 1L, 2L, "100.000", LocalDateTime.of(2026, 10, 10, 10, 0)),
                order(1L, 1L, 2L, "200.000", LocalDateTime.of(2026, 12, 5, 8, 30))));

        ArgumentCaptor<ForecastItem> itemCap = ArgumentCaptor.forClass(ForecastItem.class);
        doAnswer(inv -> 1).when(itemMapper).insert(itemCap.capture());
        ArgumentCaptor<DomainEvent> eventCap = ArgumentCaptor.forClass(DomainEvent.class);

        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(itemCap.getAllValues()).hasSize(2);
        assertThat(itemCap.getAllValues()).allMatch(i -> i.getAlertFlag() == 1);
        assertThat(vo.getItems()).allMatch(i -> Boolean.TRUE.equals(i.getAlertFlag()));

        verify(eventBus, times(2)).publish(eventCap.capture());
        ForecastEvent.Completed completed = (ForecastEvent.Completed) eventCap.getAllValues().get(0);
        assertThat(completed.getAlertCount()).isEqualTo(2);
        assertThat(completed.getTotalForecastQty()).isEqualByComparingTo("200.0000");
        ForecastEvent.DemandAlert alert = (ForecastEvent.DemandAlert) eventCap.getAllValues().get(1);
        assertThat(alert.eventType()).isEqualTo("demand.alert");
        assertThat(alert.tenantId()).isEqualTo(1L);
        assertThat(alert.aggregateId()).isEqualTo("900");
        assertThat(alert.getAlertCount()).isEqualTo(2);
        assertThat(alert.getMaxForecastQty()).isEqualByComparingTo("100.0000");
        assertThat(alert.getThreshold()).isEqualByComparingTo("99.99");
    }

    @Test
    @DisplayName("执行：阈值等于预测值（严格大于才预警）→ 不置预警、不发 demand.alert")
    void executeDoesNotFlagAlertWhenForecastEqualsThreshold() {
        ForecastRun r = run("PENDING");
        r.setAlertThreshold(new BigDecimal("100.0000"));
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(eq(1L), any(), any())).thenReturn(List.of(
                order(1L, 1L, 2L, "100.000", LocalDateTime.of(2026, 10, 10, 10, 0)),
                order(1L, 1L, 2L, "200.000", LocalDateTime.of(2026, 12, 5, 8, 30))));

        ArgumentCaptor<ForecastItem> itemCap = ArgumentCaptor.forClass(ForecastItem.class);
        doAnswer(inv -> 1).when(itemMapper).insert(itemCap.capture());
        ArgumentCaptor<DomainEvent> eventCap = ArgumentCaptor.forClass(DomainEvent.class);

        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(itemCap.getAllValues()).allMatch(i -> i.getAlertFlag() == 0);
        verify(eventBus).publish(eventCap.capture());
        assertThat(eventCap.getValue()).isInstanceOf(ForecastEvent.Completed.class);
        assertThat(((ForecastEvent.Completed) eventCap.getValue()).getAlertCount()).isZero();
    }

    @Test
    @DisplayName("执行：ROUTE 维度只统计 origin-dest 匹配的订单")
    void executeFiltersRouteDimension() {
        ForecastRun r = run("PENDING");
        r.setDimensionType("ROUTE");
        r.setDimensionKey("12-34");
        r.setLookbackPeriods(1);
        r.setHorizonPeriods(1);
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(eq(1L), any(), any())).thenReturn(List.of(
                order(5L, 12L, 34L, "60.000", LocalDateTime.of(2026, 12, 10, 9, 0)),
                order(5L, 12L, 35L, "999.000", LocalDateTime.of(2026, 12, 11, 9, 0)),
                order(5L, 34L, 12L, "888.000", LocalDateTime.of(2026, 12, 12, 9, 0))));

        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("COMPLETED");
        assertThat(vo.getItems()).hasSize(1);
        assertThat(vo.getItems().get(0).getForecastQty()).isEqualByComparingTo("60.0000");
        assertThat(vo.getItems().get(0).getLowerBound()).isEqualByComparingTo("60.0000");
        assertThat(vo.getItems().get(0).getUpperBound()).isEqualByComparingTo("60.0000");
        assertThat(vo.getItems().get(0).getPeriodStart()).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    @DisplayName("执行：查询抛异常 → FAILED + fail_reason、清明细、发 forecast.failed、返回失败 VO")
    void executeMarksRunFailedAndPublishesFailedOnException() {
        ForecastRun r = run("PENDING");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(any(), any(), any())).thenThrow(new RuntimeException("boom"));

        ArgumentCaptor<DomainEvent> eventCap = ArgumentCaptor.forClass(DomainEvent.class);
        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).isEqualTo("boom");
        assertThat(vo.getItems()).isEmpty();
        assertThat(vo.getStartedAt()).isNotNull();
        assertThat(vo.getCompletedAt()).isNotNull();
        assertThat(r.getStatus()).isEqualTo("FAILED");

        verify(itemMapper).delete(ArgumentMatchers.<Wrapper<ForecastItem>>any());
        verify(itemMapper, never()).insert(any(ForecastItem.class));
        verify(runMapper, times(2)).updateById(r);
        verify(eventBus).publish(eventCap.capture());
        assertThat(eventCap.getValue()).isInstanceOf(ForecastEvent.Failed.class);
        ForecastEvent.Failed ev = (ForecastEvent.Failed) eventCap.getValue();
        assertThat(ev.tenantId()).isEqualTo(1L);
        assertThat(ev.aggregateId()).isEqualTo("900");
        assertThat(ev.getFailReason()).isEqualTo("boom");
    }

    @Test
    @DisplayName("执行：fail_reason 超 255 字符截断")
    void executeTruncatesLongFailReason() {
        ForecastRun r = run("PENDING");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(orderViewMapper.selectOrders(any(), any(), any()))
                .thenThrow(new RuntimeException("x".repeat(300)));

        ForecastDtos.RunVO vo = service.execute(900L);

        assertThat(vo.getStatus()).isEqualTo("FAILED");
        assertThat(vo.getFailReason()).hasSize(255);
    }

    @Test
    @DisplayName("执行：非 PENDING（RUNNING/COMPLETED/FAILED/RECALIBRATED）→ RUN_STATE_INVALID 且无副作用")
    void executeRejectsNonPendingRuns() {
        for (String status : List.of("RUNNING", "COMPLETED", "FAILED", "RECALIBRATED")) {
            when(runMapper.selectById(900L)).thenReturn(run(status));
            assertForecastError(() -> service.execute(900L), ForecastErrorCode.RUN_STATE_INVALID);
        }
        verify(runMapper, never()).updateById(any(ForecastRun.class));
        verifyNoInteractions(itemMapper, orderViewMapper, eventBus);
    }

    // ------------------------------------------------------------------ recalibrate

    @Test
    @DisplayName("校准：回填两期实际/绝对误差，MAPE=17.0940，RECALIBRATED，发 forecast.recalibrated")
    void recalibrateBackfillsActualsAndMape() {
        ForecastRun r = run("COMPLETED");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(itemMapper.selectList(any())).thenReturn(List.of(
                item(1, "2027-01-01", "2027-01-31", "100.0000", 0),
                item(2, "2027-02-01", "2027-02-28", "100.0000", 0)));
        when(orderViewMapper.selectOrders(1L,
                LocalDateTime.of(2027, 1, 1, 0, 0), LocalDateTime.of(2027, 3, 1, 0, 0)))
                .thenReturn(List.of(
                        order(1L, 1L, 2L, "90.000", LocalDateTime.of(2027, 1, 15, 10, 0)),
                        order(1L, 1L, 2L, "130.000", LocalDateTime.of(2027, 2, 20, 10, 0)),
                        order(1L, 1L, 2L, "50.000", LocalDateTime.of(2027, 3, 2, 10, 0))));

        ArgumentCaptor<DomainEvent> eventCap = ArgumentCaptor.forClass(DomainEvent.class);
        ForecastDtos.RunVO vo = service.recalibrate(900L);

        assertThat(vo.getStatus()).isEqualTo("RECALIBRATED");
        assertThat(vo.getMape()).isEqualByComparingTo("17.0940");
        assertThat(vo.getRecalibratedAt()).isNotNull();
        assertThat(vo.getItems()).hasSize(2);
        assertThat(vo.getItems().get(0).getActualQty()).isEqualByComparingTo("90.0000");
        assertThat(vo.getItems().get(0).getAbsError()).isEqualByComparingTo("10.0000");
        assertThat(vo.getItems().get(1).getActualQty()).isEqualByComparingTo("130.0000");
        assertThat(vo.getItems().get(1).getAbsError()).isEqualByComparingTo("30.0000");

        verify(itemMapper, times(2)).updateById(any(ForecastItem.class));
        verify(runMapper).updateById(r);
        verify(eventBus).publish(eventCap.capture());
        assertThat(eventCap.getValue()).isInstanceOf(ForecastEvent.Recalibrated.class);
        ForecastEvent.Recalibrated ev = (ForecastEvent.Recalibrated) eventCap.getValue();
        assertThat(ev.tenantId()).isEqualTo(1L);
        assertThat(ev.aggregateId()).isEqualTo("900");
        assertThat(ev.getItemCount()).isEqualTo(2);
        assertThat(ev.getMape()).isEqualByComparingTo("17.0940");
    }

    @Test
    @DisplayName("校准：MAPE 仅统计实际>0 的期（0 实际期误差=预测值）")
    void recalibrateMapeExcludesZeroActualPeriods() {
        ForecastRun r = run("COMPLETED");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(itemMapper.selectList(any())).thenReturn(List.of(
                item(1, "2027-01-01", "2027-01-31", "100.0000", 0),
                item(2, "2027-02-01", "2027-02-28", "100.0000", 0)));
        when(orderViewMapper.selectOrders(eq(1L), any(), any())).thenReturn(List.of(
                order(1L, 1L, 2L, "80.000", LocalDateTime.of(2027, 1, 15, 10, 0))));

        ForecastDtos.RunVO vo = service.recalibrate(900L);

        assertThat(vo.getStatus()).isEqualTo("RECALIBRATED");
        assertThat(vo.getMape()).isEqualByComparingTo("25.0000");
        assertThat(vo.getItems().get(0).getActualQty()).isEqualByComparingTo("80.0000");
        assertThat(vo.getItems().get(0).getAbsError()).isEqualByComparingTo("20.0000");
        assertThat(vo.getItems().get(1).getActualQty()).isEqualByComparingTo("0.0000");
        assertThat(vo.getItems().get(1).getAbsError()).isEqualByComparingTo("100.0000");
    }

    @Test
    @DisplayName("校准：全期无实际 → RUN_NO_ACTUAL，不改状态/明细/不发事件")
    void recalibrateRejectsWhenNoActual() {
        ForecastRun r = run("COMPLETED");
        when(runMapper.selectById(900L)).thenReturn(r);
        when(itemMapper.selectList(any())).thenReturn(List.of(
                item(1, "2027-01-01", "2027-01-31", "100.0000", 0),
                item(2, "2027-02-01", "2027-02-28", "100.0000", 0)));
        when(orderViewMapper.selectOrders(eq(1L), any(), any())).thenReturn(List.of());

        assertForecastError(() -> service.recalibrate(900L), ForecastErrorCode.RUN_NO_ACTUAL);

        assertThat(r.getStatus()).isEqualTo("COMPLETED");
        verify(itemMapper, never()).updateById(any(ForecastItem.class));
        verify(runMapper, never()).updateById(any(ForecastRun.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("校准：非 COMPLETED → RUN_STATE_INVALID 且无副作用")
    void recalibrateRejectsNonCompletedStatus() {
        for (String status : List.of("PENDING", "RUNNING", "FAILED", "RECALIBRATED")) {
            when(runMapper.selectById(900L)).thenReturn(run(status));
            assertForecastError(() -> service.recalibrate(900L), ForecastErrorCode.RUN_STATE_INVALID);
        }
        verify(runMapper, never()).updateById(any(ForecastRun.class));
        verifyNoInteractions(itemMapper, orderViewMapper, eventBus);
    }
}
