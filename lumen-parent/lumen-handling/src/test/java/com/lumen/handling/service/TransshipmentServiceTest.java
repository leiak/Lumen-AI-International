package com.lumen.handling.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.TransshipmentTask;
import com.lumen.handling.event.HandlingEvent;
import com.lumen.handling.mapper.TransshipmentTaskMapper;
import com.lumen.handling.service.impl.TransshipmentServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.service.OrderService;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.mapper.OrderSegmentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransshipmentServiceTest {

    @Mock private TransshipmentTaskMapper mapper;
    @Mock private OrderSegmentMapper segmentMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private OrderService orderService;
    @Mock private SegmentHandoverPort handoverPort;

    private TransshipmentService service;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{TransshipmentTask.class, OrderSegment.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        service = new TransshipmentServiceImpl(mapper, segmentMapper, numberGenerator,
                stateMachineEngine, eventBus, orderService, handoverPort);
        when(numberGenerator.generate("TSK")).thenReturn("TSK-000001");
    }

    @Test
    @DisplayName("创建转运任务成功，段归属校验通过")
    void createSuccess() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(segmentMapper.selectOne(any())).thenReturn(seg(7L));
        when(mapper.insert(any(TransshipmentTask.class))).thenReturn(1);

        HandlingDtos.TaskView view = service.create(1L, req("DIRECT"));

        assertThat(view.tsStatus()).isEqualTo("PENDING");
        assertThat(view.taskNo()).isEqualTo("TSK-000001");
        verify(segmentMapper, times(2)).selectOne(any());
    }

    @Test
    @DisplayName("request_id 幂等：命中既有任务不重复创建")
    void createIdempotent() {
        when(mapper.selectOne(any())).thenReturn(task("PENDING"));

        service.create(1L, req("DIRECT"));
        service.create(1L, req("DIRECT"));

        verify(mapper, never()).insert(any(TransshipmentTask.class));
    }

    @Test
    @DisplayName("非法 ts_mode 拒绝")
    void invalidModeRejected() {
        assertThatThrownBy(() -> service.create(1L, req("FLY")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode().getCode())
                .isEqualTo(HandlingErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("段不属于委托单拒绝")
    void foreignSegmentRejected() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(segmentMapper.selectOne(any())).thenReturn(seg(999L));

        assertThatThrownBy(() -> service.create(1L, req("DIRECT")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode().getCode())
                .isEqualTo(HandlingErrorCode.SEGMENT_NOT_FOUND.getCode());
    }

    @Test
    @DisplayName("推进 PENDING→ARRIVED 发 ts.arrived")
    void advancePublishesEvent() {
        when(mapper.selectOne(any())).thenReturn(task("PENDING"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.TaskView view = service.advance(1L, 10L,
                new HandlingDtos.AdvanceRequest("arrive", "arrived", null));

        assertThat(view.tsStatus()).isEqualTo("ARRIVED");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.TS_ARRIVED);
        verify(stateMachineEngine).assertTransition("TS", "PENDING", "ARRIVED");
    }

    @Test
    @DisplayName("换装完成回调段交接端口（不重复发 segment.handover 事件）")
    void transferCallsHandoverPort() {
        when(mapper.selectOne(any())).thenReturn(task("LOADING"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        service.advance(1L, 10L, new HandlingDtos.AdvanceRequest("transfer", "done", "DOC-1"));

        verify(handoverPort).onTransferred(1L, 7L, 10L, 11L, "DOC-1");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.TS_TRANSFERRED);
    }

    @Test
    @DisplayName("非法状态转换拒绝")
    void illegalTransitionRejected() {
        when(mapper.selectOne(any())).thenReturn(task("DEPARTED"));
        doThrow(new StateMachineException("illegal")).when(stateMachineEngine)
                .assertTransition(anyString(), anyString(), anyString());

        assertThatThrownBy(() -> service.advance(1L, 10L,
                new HandlingDtos.AdvanceRequest("arrive", "x", null)))
                .isInstanceOf(StateMachineException.class);
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("CAS 失败抛状态转换异常")
    void casFailureRejected() {
        when(mapper.selectOne(any())).thenReturn(task("PENDING"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> service.advance(1L, 10L,
                new HandlingDtos.AdvanceRequest("arrive", "x", null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode().getCode())
                .isEqualTo(HandlingErrorCode.STATE_TRANSITION_INVALID.getCode());
    }

    private static HandlingDtos.CreateTaskRequest req(String mode) {
        return new HandlingDtos.CreateTaskRequest(7L, 10L, 11L, 2L, mode,
                LocalDateTime.of(2026, 12, 12, 10, 0), "REQ-T-1", "remark");
    }

    private static TransshipmentTask task(String status) {
        TransshipmentTask t = new TransshipmentTask();
        t.setId(10L);
        t.setTenantId(1L);
        t.setTaskNo("TSK-000001");
        t.setOrderId(7L);
        t.setFromSegmentId(10L);
        t.setToSegmentId(11L);
        t.setTsMode("DIRECT");
        t.setTsStatus(status);
        t.setRequestId("REQ-T-1");
        return t;
    }

    private static OrderSegment seg(Long orderId) {
        OrderSegment s = new OrderSegment();
        s.setId(10L);
        s.setTenantId(1L);
        s.setOrderId(orderId);
        return s;
    }

    // ================================================================
    // 4.40 客户侧转运任务详情 getOwned
    // ================================================================

    @Test
    @DisplayName("getOwned: 同客户返回任务视图")
    void getOwned_sameCustomer_returnsView() {
        when(mapper.selectOne(any())).thenReturn(task("LOADING"));
        when(orderService.getOwned(7L, 77L)).thenReturn(org.mockito.Mockito.mock(
                com.lumen.order.dto.OrderDetailView.class));

        HandlingDtos.TaskView view = service.getOwned(1L, 10L, 77L);

        assertThat(view.id()).isEqualTo(10L);
        assertThat(view.orderId()).isEqualTo(7L);
        verify(orderService).getOwned(7L, 77L);
    }

    @Test
    @DisplayName("getOwned: 跨客户抛 CUSTOMER_MISMATCH 且不返回任务内容")
    void getOwned_otherCustomer_throwsMismatch() {
        when(mapper.selectOne(any())).thenReturn(task("LOADING"));
        when(orderService.getOwned(7L, 88L)).thenThrow(
                new com.lumen.order.exception.OrderException(
                        com.lumen.order.error.OrderErrorCode.ORDER_NOT_FOUND));

        assertThatThrownBy(() -> service.getOwned(1L, 10L, 88L))
                .isInstanceOf(HandlingException.class)
                .hasMessageContaining("不属于当前客户");
        verify(orderService).getOwned(7L, 88L);
    }

    @Test
    @DisplayName("getOwned: 任务不存在抛 NOT_FOUND 且不查归属")
    void getOwned_missingTask_throwsNotFound() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.getOwned(1L, 999L, 77L))
                .isInstanceOf(HandlingException.class);
        verify(orderService, never()).getOwned(any(), any());
    }

    @Test
    @DisplayName("list：按状态/委托单过滤并按 id 倒序")
    void listFilters() {
        when(mapper.selectList(any())).thenReturn(java.util.List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.lumen.handling.entity.TransshipmentTask>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, "LOADING", 7L);
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "LOADING", 7L);
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
    }
}
