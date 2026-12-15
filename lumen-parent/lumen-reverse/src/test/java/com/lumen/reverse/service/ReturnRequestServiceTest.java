package com.lumen.reverse.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.impl.DefaultReturnApprovalPolicy;
import com.lumen.reverse.service.impl.ReturnRequestServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 退货申请与 EP-R1 审批单测. */
@ExtendWith(MockitoExtension.class)
class ReturnRequestServiceTest {
    @Mock private ReturnRequestMapper mapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private OrderService orderService;

    private ReturnRequestService service;

    @BeforeEach
    void setUp() {
        // MP 的 LambdaQueryWrapper 依赖 TableInfo 缓存：纯 Mockito 下需先注册实体元数据。
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        assistant.setCurrentNamespace(ReturnRequest.class.getName());
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ReturnRequest.class);
        service = new ReturnRequestServiceImpl(mapper, numberGenerator, stateMachineEngine,
                eventBus, orderService, new DefaultReturnApprovalPolicy());
    }

    @Test
    @DisplayName("创建申请：编号/枚举校验/DRAFT 起步/事件无")
    void create() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(numberGenerator.generate("RTN")).thenReturn("RTN-001");
        when(mapper.insert(any(ReturnRequest.class))).thenReturn(1);

        ReverseDtos.RequestView view = service.create(1L, req());

        assertThat(view.returnNo()).isEqualTo("RTN-001");
        assertThat(view.requestStatus()).isEqualTo("DRAFT");
        verify(mapper, times(1)).insert(any(ReturnRequest.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("request_id 幂等：命中既有直接返回，不重复落库")
    void duplicateRequestIdIsIdempotent() {
        when(mapper.selectOne(any())).thenReturn(row("DRAFT"));

        service.create(1L, req());

        verify(mapper, never()).insert(any(ReturnRequest.class));
        verify(numberGenerator, never()).generate(anyString());
    }

    @Test
    @DisplayName("非法退货类型被拒")
    void invalidTypeRejected() {
        ReverseDtos.CreateRequest bad = new ReverseDtos.CreateRequest(9L, 1L, "BOGUS",
                "理由", null, null, "req-bad");
        assertThatThrownBy(() -> service.create(1L, bad))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.RETURN_TYPE_INVALID.getCode());
    }

    @Test
    @DisplayName("审批通过：EP-R1 默认规则 + rv.approved")
    void approve() {
        when(mapper.selectOne(any())).thenReturn(row("PENDING_APPROVAL"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        ReverseDtos.RequestView view = service.approve(1L, 5L,
                new ReverseDtos.DecisionRequest(88L, "ok"));

        assertThat(view.requestStatus()).isEqualTo("APPROVED");
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    @DisplayName("审批未通过（理由为空）→ APPROVAL_REJECTED")
    void approveRejectedByPolicy() {
        ReturnRequest row = row("PENDING_APPROVAL");
        row.setReason(null);
        when(mapper.selectOne(any())).thenReturn(row);

        assertThatThrownBy(() -> service.approve(1L, 5L,
                new ReverseDtos.DecisionRequest(88L, "ok")))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.APPROVAL_REJECTED.getCode());
    }

    @Test
    @DisplayName("驳回：理由必填")
    void rejectRequiresReason() {
        assertThatThrownBy(() -> service.reject(1L, 5L,
                new ReverseDtos.DecisionRequest(88L, "")))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.APPROVAL_REQUIRED.getCode());
    }

    @Test
    @DisplayName("submit 发 rv.requested；非法转换被状态机拦截")
    void submitAndIllegalTransition() {
        when(mapper.selectOne(any())).thenReturn(row("DRAFT"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        service.submit(1L, 5L);
        ArgumentCaptor<com.lumen.extension.outbox.DomainEvent> captor =
                ArgumentCaptor.forClass(com.lumen.extension.outbox.DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ReverseEvent.RV_REQUESTED);

        doThrow(new StateMachineException("illegal")).when(stateMachineEngine)
                .assertTransition(anyString(), anyString(), anyString());
        assertThatThrownBy(() -> service.submit(1L, 5L))
                .isInstanceOf(StateMachineException.class);
    }

    @Test
    @DisplayName("CAS 并发冲突：update 返回 0 → STATE_TRANSITION_INVALID")
    void casConflict() {
        when(mapper.selectOne(any())).thenReturn(row("DRAFT"));
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);
        assertThatThrownBy(() -> service.submit(1L, 5L))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.STATE_TRANSITION_INVALID.getCode());
    }

    @Test
    @DisplayName("客户视图：跨客户 CUSTOMER_MISMATCH")
    void ownedCrossCustomerRejected() {
        when(mapper.selectOne(any())).thenReturn(row("APPROVED"));
        assertThatThrownBy(() -> service.getOwned(1L, 5L, 999L))
                .isInstanceOf(ReverseException.class)
                .extracting(e -> ((ReverseException) e).getErrorCode().getCode())
                .isEqualTo(ReverseErrorCode.CUSTOMER_MISMATCH.getCode());
    }

    private static ReverseDtos.CreateRequest req() {
        return new ReverseDtos.CreateRequest(9L, 1L, "QUALITY", "破损", "DAMAGED", null, "req-1");
    }

    private static ReturnRequest row(String status) {
        ReturnRequest r = new ReturnRequest();
        r.setId(5L);
        r.setTenantId(1L);
        r.setReturnNo("RTN-001");
        r.setRequestId("req-1");
        r.setCustomerId(9L);
        r.setOrderId(1L);
        r.setReturnType("QUALITY");
        r.setReason("破损");
        r.setRequestStatus(status);
        r.setReturnQty(java.math.BigDecimal.ONE);
        r.setDecisionAt(LocalDateTime.now());
        return r;
    }

    @Test
    @DisplayName("list：按状态/客户过滤并按 id 倒序")
    void listFilters() {
        when(mapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<com.lumen.reverse.entity.ReturnRequest>> cap =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        service.list(1L, "APPROVED", 9L);
        verify(mapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "APPROVED", 9L);
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
    }
}
