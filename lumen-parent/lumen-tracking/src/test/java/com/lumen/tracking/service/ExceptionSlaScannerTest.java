package com.lumen.tracking.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.tracking.entity.ExceptionEvent;
import com.lumen.tracking.mapper.ExceptionEventMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExceptionSlaScannerTest {

    @Mock private ExceptionEventMapper mapper;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private ExceptionSlaScanner scanner;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(ExceptionEvent.class.getName());
        TableInfoHelper.initTableInfo(assistant, ExceptionEvent.class);
        when(mapper.update(any(), any())).thenReturn(1);
        scanner = new ExceptionSlaScanner(mapper, stateMachineEngine, eventBus);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("超时异常 CAS 升级并发事件")
    void escalatesOverdueRows() {
        when(mapper.selectList(any())).thenReturn(List.of(
                exception("PROCESSING", 0), exception("ESCALATED", 1)));

        int count = scanner.scan();

        assertThat(count).isEqualTo(2);
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .containsOnly("tracking.exception_escalated");
        assertThat(TenantContext.get()).isNull();
    }

    @Test
    @DisplayName("调用前已有租户上下文：扫描后原样还回")
    void restoresSavedTenant() {
        TenantContext.set(99L);
        when(mapper.selectList(any())).thenReturn(List.of());

        scanner.scan();

        assertThat(TenantContext.get()).isEqualTo(99L);
    }

    @Test
    @DisplayName("单行失败不阻断后续行")
    void oneFailureDoesNotBlockBatch() {
        ExceptionEvent bad = exception("PENDING", 0);
        bad.setId(-1L);
        when(mapper.selectList(any())).thenReturn(List.of(bad, exception("PROCESSING", 0)));
        when(mapper.update(any(), any())).thenReturn(0, 1);

        int count = scanner.scan();

        assertThat(count).isEqualTo(1);
        verify(eventBus, times(1)).publish(any());
    }

    private static ExceptionEvent exception(String status, int level) {
        ExceptionEvent row = new ExceptionEvent();
        row.setId(400L);
        row.setTenantId(1L);
        row.setOrderId(7L);
        row.setExceptionType("DELAY");
        row.setSeverity("MEDIUM");
        row.setStatus(status);
        row.setEscalatedLevel(level);
        row.setSlaFirstResponseAt(LocalDateTime.now().minusHours(2));
        row.setSlaResolveAt(LocalDateTime.now().minusDays(2));
        return row;
    }
}
