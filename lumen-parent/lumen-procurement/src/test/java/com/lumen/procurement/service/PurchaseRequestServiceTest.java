package com.lumen.procurement.service;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseRequest;
import com.lumen.procurement.entity.PurchaseRequestItem;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseRequestItemMapper;
import com.lumen.procurement.mapper.PurchaseRequestMapper;
import com.lumen.procurement.service.impl.PurchaseRequestServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 采购申请与 EP-P1 审批单测. */
@ExtendWith(MockitoExtension.class)
class PurchaseRequestServiceTest {

    @Mock private PurchaseRequestMapper mapper;
    @Mock private PurchaseRequestItemMapper itemMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private PurchaseApprovalPolicy approvalPolicy;

    private PurchaseRequestService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseRequestServiceImpl(mapper, itemMapper, numberGenerator,
                stateMachineEngine, eventBus, approvalPolicy);
    }

    @Test
    @DisplayName("创建申请：PR 编号 + 明细汇总 + DRAFT")
    void create() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(numberGenerator.generate("PR")).thenReturn("PR-001");
        when(mapper.insert(any(PurchaseRequest.class))).thenReturn(1);
        when(itemMapper.insert(any(PurchaseRequestItem.class))).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of());

        ProcurementDtos.RequestView view = service.create(1L, new ProcurementDtos.CreateRequestRequest(
                "REQ-1", 88L, "PACKAGING", BigDecimal.valueOf(1000), "CNY", "补货",
                List.of(new ProcurementDtos.RequestItemRequest("SKU-1", "纸箱", BigDecimal.TEN,
                        BigDecimal.valueOf(20), "PCS"))));

        assertThat(view.prNo()).isEqualTo("PR-001");
        assertThat(view.totalAmount()).isEqualByComparingTo("200");
        assertThat(view.requestStatus()).isEqualTo("DRAFT");
        verify(itemMapper, times(1)).insert(any(PurchaseRequestItem.class));
    }

    @Test
    @DisplayName("request_id 幂等：命中既有申请直接返回")
    void createIdempotent() {
        when(mapper.selectOne(any())).thenReturn(request("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of());

        service.create(1L, new ProcurementDtos.CreateRequestRequest(
                "REQ-1", 88L, "PACKAGING", BigDecimal.valueOf(1000), "CNY", null, List.of()));

        verify(mapper, never()).insert(any(PurchaseRequest.class));
    }

    @Test
    @DisplayName("明细数量为负数被拒")
    void negativeQtyRejected() {
        when(mapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.create(1L, new ProcurementDtos.CreateRequestRequest(
                "REQ-1", 88L, "PACKAGING", BigDecimal.valueOf(1000), "CNY", null,
                List.of(new ProcurementDtos.RequestItemRequest("SKU-1", "纸箱", BigDecimal.valueOf(-1),
                        BigDecimal.TEN, "PCS")))))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.REQUEST_ITEM_INVALID.getCode());
    }

    @Test
    @DisplayName("提交：DRAFT→PENDING_APPROVAL + pu.requested")
    void submit() {
        when(mapper.selectOne(any())).thenReturn(request("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        when(mapper.update(any(PurchaseRequest.class), any())).thenReturn(1);

        ProcurementDtos.RequestView view = service.submit(1L, 7L);

        assertThat(view.requestStatus()).isEqualTo("PENDING_APPROVAL");
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ProcurementEvent.PU_REQUESTED);
    }

    @Test
    @DisplayName("超预算提交被拒")
    void budgetExceeded() {
        PurchaseRequest row = request("DRAFT");
        row.setTotalAmount(BigDecimal.valueOf(200));
        row.setBudgetAmount(BigDecimal.valueOf(100));
        when(mapper.selectOne(any())).thenReturn(row);
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));

        assertThatThrownBy(() -> service.submit(1L, 7L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.BUDGET_EXCEEDED.getCode());
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("审批通过：PENDING_APPROVAL→APPROVED + pu.approved")
    void approve() {
        when(mapper.selectOne(any())).thenReturn(request("PENDING_APPROVAL"));
        when(approvalPolicy.approve(any(), any(), any(), any())).thenReturn(true);
        when(mapper.update(any(PurchaseRequest.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));

        ProcurementDtos.RequestView view = service.approve(1L, 7L,
                new ProcurementDtos.DecisionRequest(88L, "MANAGER", "同意"));

        assertThat(view.requestStatus()).isEqualTo("APPROVED");
        assertThat(view.approverId()).isEqualTo(88L);
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ProcurementEvent.PU_APPROVED);
    }

    @Test
    @DisplayName("超阈值缺 DIRECTOR 被拒")
    void directorRequired() {
        when(mapper.selectOne(any())).thenReturn(request("PENDING_APPROVAL"));
        when(approvalPolicy.approve(any(), any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.approve(1L, 7L,
                new ProcurementDtos.DecisionRequest(88L, "MANAGER", "同意")))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.APPROVAL_REJECTED.getCode());
    }

    @Test
    @DisplayName("审批人必填")
    void approverRequired() {
        assertThatThrownBy(() -> service.approve(1L, 7L,
                new ProcurementDtos.DecisionRequest(null, "DIRECTOR", "同意")))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.APPROVAL_REQUIRED.getCode());
    }

    @Test
    @DisplayName("驳回原因必填")
    void rejectReasonRequired() {
        assertThatThrownBy(() -> service.reject(1L, 7L,
                new ProcurementDtos.DecisionRequest(88L, null, " ")))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.APPROVAL_REQUIRED.getCode());
    }

    @Test
    @DisplayName("驳回：PENDING_APPROVAL→REJECTED + pu.rejected")
    void reject() {
        when(mapper.selectOne(any())).thenReturn(request("PENDING_APPROVAL"));
        when(mapper.update(any(PurchaseRequest.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));

        ProcurementDtos.RequestView view = service.reject(1L, 7L,
                new ProcurementDtos.DecisionRequest(88L, null, "预算不足"));

        assertThat(view.requestStatus()).isEqualTo("REJECTED");
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ProcurementEvent.PU_REJECTED);
    }

    private PurchaseRequest request(String status) {
        PurchaseRequest r = new PurchaseRequest();
        r.setId(7L);
        r.setTenantId(1L);
        r.setPrNo("PR-001");
        r.setRequestId("REQ-1");
        r.setRequestedBy(88L);
        r.setReqType("PACKAGING");
        r.setBudgetAmount(BigDecimal.valueOf(1000));
        r.setTotalAmount(BigDecimal.valueOf(200));
        r.setCurrencyCode("CNY");
        r.setRequestStatus(status);
        return r;
    }

    private PurchaseRequestItem item() {
        PurchaseRequestItem i = new PurchaseRequestItem();
        i.setId(11L);
        i.setTenantId(1L);
        i.setPrId(7L);
        i.setSku("SKU-1");
        i.setQty(BigDecimal.TEN);
        i.setUnitPrice(BigDecimal.valueOf(20));
        i.setAmount(BigDecimal.valueOf(200));
        return i;
    }
}
