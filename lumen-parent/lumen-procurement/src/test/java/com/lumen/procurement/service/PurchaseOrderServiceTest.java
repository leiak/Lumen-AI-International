package com.lumen.procurement.service;

import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseContract;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.entity.PurchaseOrderItem;
import com.lumen.procurement.entity.PurchaseRequest;
import com.lumen.procurement.entity.PurchaseRequestItem;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.PurchaseContractMapper;
import com.lumen.procurement.mapper.PurchaseOrderItemMapper;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.mapper.PurchaseRequestItemMapper;
import com.lumen.procurement.mapper.PurchaseRequestMapper;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.service.impl.PurchaseOrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 采购订单转单/生命周期单测. */
@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceTest {

    @Mock private PurchaseOrderMapper mapper;
    @Mock private PurchaseOrderItemMapper itemMapper;
    @Mock private PurchaseRequestMapper requestMapper;
    @Mock private PurchaseRequestItemMapper requestItemMapper;
    @Mock private PurchaseSupplierMapper supplierMapper;
    @Mock private PurchaseContractMapper contractMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private InventoryReceiptPort inventoryReceiptPort;
    @Mock private PayablePort payablePort;
    @Mock private ContractVersionService contractVersionService;

    private PurchaseOrderService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseOrderServiceImpl(mapper, itemMapper, requestMapper, requestItemMapper,
                supplierMapper, contractMapper, numberGenerator, stateMachineEngine, eventBus,
                inventoryReceiptPort, payablePort, contractVersionService);
    }

    @Test
    @DisplayName("转单：PO 编号 + 明细复制 + PR CONVERTED + pu.converted/po.created")
    void createFromRequest() {
        when(requestMapper.selectOne(any())).thenReturn(request("APPROVED", null));
        when(supplierMapper.selectOne(any())).thenReturn(supplier("ACTIVE"));
        when(numberGenerator.generate("PO")).thenReturn("PO-001");
        when(mapper.insert(any(PurchaseOrder.class))).thenReturn(1);
        when(requestItemMapper.selectList(any())).thenReturn(List.of(requestItem()));
        when(itemMapper.insert(any(PurchaseOrderItem.class))).thenReturn(1);
        when(requestMapper.update(any(PurchaseRequest.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        ProcurementDtos.OrderView view = service.createFromRequest(1L, 7L,
                new ProcurementDtos.ConvertRequest(9L, null, LocalDate.now().plusDays(7), "急采"));

        assertThat(view.poNo()).isEqualTo("PO-001");
        assertThat(view.poStatus()).isEqualTo("DRAFT");
        assertThat(view.orderAmount()).isEqualByComparingTo("200");
        verify(itemMapper, times(1)).insert(any(PurchaseOrderItem.class));

        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(2)).publish(captor.capture());
        assertThat(captor.getAllValues()).extracting(DomainEvent::eventType)
                .containsExactly(ProcurementEvent.PU_CONVERTED, ProcurementEvent.PO_CREATED);
    }

    @Test
    @DisplayName("非 APPROVED 不能转单")
    void notApprovedRejected() {
        when(requestMapper.selectOne(any())).thenReturn(request("PENDING_APPROVAL", null));

        assertThatThrownBy(() -> service.createFromRequest(1L, 7L,
                new ProcurementDtos.ConvertRequest(9L, null, null, null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.REQUEST_STATE_INVALID.getCode());
    }

    @Test
    @DisplayName("停用供应商不能转单")
    void inactiveSupplierRejected() {
        when(requestMapper.selectOne(any())).thenReturn(request("APPROVED", null));
        when(supplierMapper.selectOne(any())).thenReturn(supplier("SUSPENDED"));

        assertThatThrownBy(() -> service.createFromRequest(1L, 7L,
                new ProcurementDtos.ConvertRequest(9L, null, null, null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.SUPPLIER_INACTIVE.getCode());
    }

    @Test
    @DisplayName("合同供应商不匹配被拒")
    void contractSupplierMismatch() {
        when(requestMapper.selectOne(any())).thenReturn(request("APPROVED", null));
        when(supplierMapper.selectOne(any())).thenReturn(supplier("ACTIVE"));
        PurchaseContract contract = new PurchaseContract();
        contract.setId(3L);
        contract.setSupplierId(10L);
        contract.setContractStatus("ACTIVE");
        contract.setValidFrom(LocalDate.now().minusDays(1));
        contract.setValidTo(LocalDate.now().plusDays(30));
        when(contractMapper.selectOne(any())).thenReturn(contract);

        assertThatThrownBy(() -> service.createFromRequest(1L, 7L,
                new ProcurementDtos.ConvertRequest(9L, 3L, null, null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.CONTRACT_SUPPLIER_MISMATCH.getCode());
    }

    @Test
    @DisplayName("重复转单幂等：返回既有 PO")
    void convertIdempotent() {
        when(requestMapper.selectOne(any())).thenReturn(request("CONVERTED", 55L));
        when(mapper.selectOne(any())).thenReturn(order("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        ProcurementDtos.OrderView view = service.createFromRequest(1L, 7L,
                new ProcurementDtos.ConvertRequest(9L, null, null, null));

        assertThat(view.id()).isEqualTo(55L);
        verify(mapper, never()).insert(any(PurchaseOrder.class));
    }

    @Test
    @DisplayName("提交：DRAFT→PENDING_CONFIRM + po.submitted")
    void submit() {
        when(mapper.selectOne(any())).thenReturn(order("DRAFT"));
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        ProcurementDtos.OrderView view = service.submit(1L, 55L);

        assertThat(view.poStatus()).isEqualTo("PENDING_CONFIRM");
        assertEvent(ProcurementEvent.PO_SUBMITTED);
    }

    @Test
    @DisplayName("确认：PENDING_CONFIRM→CONFIRMED + po.confirmed")
    void confirm() {
        when(mapper.selectOne(any())).thenReturn(order("PENDING_CONFIRM"));
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        ProcurementDtos.OrderView view = service.confirm(1L, 55L);

        assertThat(view.poStatus()).isEqualTo("CONFIRMED");
        assertEvent(ProcurementEvent.PO_CONFIRMED);
    }

    @Test
    @DisplayName("取消：草稿→CANCELLED + po.cancelled")
    void cancel() {
        when(mapper.selectOne(any())).thenReturn(order("DRAFT"));
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        ProcurementDtos.OrderView view = service.cancel(1L, 55L,
                new ProcurementDtos.CancelRequest("供应商拒单"));

        assertThat(view.poStatus()).isEqualTo("CANCELLED");
        assertThat(view.cancelReason()).isEqualTo("供应商拒单");
        assertEvent(ProcurementEvent.PO_CANCELLED);
    }

    @Test
    @DisplayName("取消原因必填")
    void cancelReasonRequired() {
        assertThatThrownBy(() -> service.cancel(1L, 55L, new ProcurementDtos.CancelRequest(" ")))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("部分收货：PARTIAL_RECEIVED + po.partial，不调入库/应付")
    void partialReceive() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));
        when(itemMapper.update(any(PurchaseOrderItem.class), any())).thenReturn(1);
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);

        ProcurementDtos.OrderView view = service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, "第一批",
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.valueOf(4),
                                "QUALIFIED", "ok"))));

        assertThat(view.poStatus()).isEqualTo("PARTIAL_RECEIVED");
        assertThat(view.items().get(0).receivedQty()).isEqualByComparingTo("4");
        assertEvent(ProcurementEvent.PO_PARTIAL);
        verify(inventoryReceiptPort, never()).receive(any(), any(), any());
        verify(payablePort, never()).accrue(any(), any(), any(), any());
    }

    @Test
    @DisplayName("全部收货：RECEIVED + 入库/应付端口 + po.received")
    void fullReceive() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));
        when(itemMapper.update(any(PurchaseOrderItem.class), any())).thenReturn(1);
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);

        ProcurementDtos.OrderView view = service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, "到齐",
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.TEN,
                                "QUALIFIED", "ok"))));

        assertThat(view.poStatus()).isEqualTo("RECEIVED");
        assertThat(view.receivedAt()).isNotNull();
        assertEvent(ProcurementEvent.PO_RECEIVED);
        verify(inventoryReceiptPort, times(1)).receive(any(), any(), any());
        verify(payablePort, times(1)).accrue(1L, 55L, BigDecimal.valueOf(200), "CNY");
    }

    @Test
    @DisplayName("分批补齐：PARTIAL_RECEIVED→RECEIVED")
    void partialThenFullReceive() {
        when(mapper.selectOne(any())).thenReturn(order("PARTIAL_RECEIVED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.valueOf(4))));
        when(itemMapper.update(any(PurchaseOrderItem.class), any())).thenReturn(1);
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);

        ProcurementDtos.OrderView view = service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, "补齐",
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.valueOf(6),
                                "QUALIFIED", "ok"))));

        assertThat(view.poStatus()).isEqualTo("RECEIVED");
        assertEvent(ProcurementEvent.PO_RECEIVED);
    }

    @Test
    @DisplayName("超收被拒")
    void overReceiveRejected() {
        when(mapper.selectOne(any())).thenReturn(order("PARTIAL_RECEIVED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.valueOf(4))));

        assertThatThrownBy(() -> service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, null,
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.valueOf(7),
                                "QUALIFIED", null)))))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.RECEIVE_QTY_EXCEEDED.getCode());
    }

    @Test
    @DisplayName("未知 SKU 被拒")
    void unknownSkuRejected() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        assertThatThrownBy(() -> service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, null,
                        List.of(new ProcurementDtos.ReceiveLine("SKU-X", BigDecimal.ONE,
                                "QUALIFIED", null)))))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("非法质量状态被拒")
    void invalidQualityRejected() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        assertThatThrownBy(() -> service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, null,
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.ONE,
                                "BROKEN", null)))))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.QUALITY_STATUS_INVALID.getCode());
    }

    @Test
    @DisplayName("收货数量必须大于 0")
    void zeroQtyRejected() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.ZERO)));

        assertThatThrownBy(() -> service.receive(1L, 55L,
                new ProcurementDtos.ReceiveRequest(88L, null,
                        List.of(new ProcurementDtos.ReceiveLine("SKU-1", BigDecimal.ZERO,
                                "QUALIFIED", null)))))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("关单：RECEIVED→CLOSED + po.closed")
    void close() {
        when(mapper.selectOne(any())).thenReturn(order("RECEIVED"));
        when(mapper.update(any(PurchaseOrder.class), any())).thenReturn(1);
        when(itemMapper.selectList(any())).thenReturn(List.of(orderItem(BigDecimal.TEN)));

        ProcurementDtos.OrderView view = service.close(1L, 55L);

        assertThat(view.poStatus()).isEqualTo("CLOSED");
        assertEvent(ProcurementEvent.PO_CLOSED);
    }

    @Test
    @DisplayName("未全部到货不能关单")
    void closeBeforeReceivedRejected() {
        when(mapper.selectOne(any())).thenReturn(order("CONFIRMED"));

        assertThatThrownBy(() -> service.close(1L, 55L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.ORDER_STATE_INVALID.getCode());
    }

    private void assertEvent(String type) {
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(type);
    }

    private PurchaseRequest request(String status, Long poId) {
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
        r.setPoId(poId);
        return r;
    }

    private PurchaseSupplier supplier(String status) {
        PurchaseSupplier s = new PurchaseSupplier();
        s.setId(9L);
        s.setTenantId(1L);
        s.setSupplierStatus(status);
        return s;
    }

    private PurchaseRequestItem requestItem() {
        PurchaseRequestItem i = new PurchaseRequestItem();
        i.setId(11L);
        i.setTenantId(1L);
        i.setPrId(7L);
        i.setSku("SKU-1");
        i.setItemName("纸箱");
        i.setQty(BigDecimal.TEN);
        i.setUnitPrice(BigDecimal.valueOf(20));
        i.setAmount(BigDecimal.valueOf(200));
        i.setUom("PCS");
        return i;
    }

    private PurchaseOrder order(String status) {
        PurchaseOrder o = new PurchaseOrder();
        o.setId(55L);
        o.setTenantId(1L);
        o.setPoNo("PO-001");
        o.setPrId(7L);
        o.setSupplierId(9L);
        o.setPoStatus(status);
        o.setOrderAmount(BigDecimal.valueOf(200));
        o.setCurrencyCode("CNY");
        return o;
    }

    private PurchaseOrderItem orderItem(BigDecimal received) {
        PurchaseOrderItem i = new PurchaseOrderItem();
        i.setId(77L);
        i.setTenantId(1L);
        i.setPoId(55L);
        i.setSku("SKU-1");
        i.setQty(BigDecimal.TEN);
        i.setUnitPrice(BigDecimal.valueOf(20));
        i.setAmount(BigDecimal.valueOf(200));
        i.setReceivedQty(received);
        i.setQualityStatus("PENDING");
        return i;
    }
}
