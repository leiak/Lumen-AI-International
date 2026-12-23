package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
import com.lumen.procurement.service.ContractVersionService;
import com.lumen.procurement.service.InventoryReceiptPort;
import com.lumen.procurement.service.PayablePort;
import com.lumen.procurement.service.PurchaseOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** 采购订单服务实现（转单/生命周期/收货质检/关单）. */
@Service
@RequiredArgsConstructor
public class PurchaseOrderServiceImpl implements PurchaseOrderService {

    private static final String ORDER_SM = "PURCHASE_ORDER";
    private static final String REQUEST_SM = "PURCHASE_REQUEST";
    private static final Set<String> QUALITY = Set.of("QUALIFIED", "UNQUALIFIED", "REPLACE");
    private static final Set<String> CANCELLABLE = Set.of("DRAFT", "PENDING_CONFIRM");

    private final PurchaseOrderMapper mapper;
    private final PurchaseOrderItemMapper itemMapper;
    private final PurchaseRequestMapper requestMapper;
    private final PurchaseRequestItemMapper requestItemMapper;
    private final PurchaseSupplierMapper supplierMapper;
    private final PurchaseContractMapper contractMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final InventoryReceiptPort inventoryReceiptPort;
    private final PayablePort payablePort;
    private final ContractVersionService contractVersionService;

    @Override
    @Transactional
    public ProcurementDtos.OrderView createFromRequest(Long tenantId, Long requestId,
                                                       ProcurementDtos.ConvertRequest req) {
        PurchaseRequest pr = requireRequest(tenantId, requestId);
        if (pr.getPoId() != null) {
            PurchaseOrder existing = mapper.selectOne(new LambdaQueryWrapper<PurchaseOrder>()
                    .eq(PurchaseOrder::getTenantId, tenantId)
                    .eq(PurchaseOrder::getId, pr.getPoId())
                    .last("LIMIT 1"));
            if (existing == null) throw new ProcurementException(ProcurementErrorCode.ORDER_NOT_FOUND);
            return toView(existing, itemsOf(tenantId, existing.getId()));
        }
        if (!"APPROVED".equals(pr.getRequestStatus())) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_STATE_INVALID,
                    "仅 APPROVED 可转单，当前=" + pr.getRequestStatus());
        }
        if (req == null || req.supplierId() == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        PurchaseSupplier supplier = requireSupplier(tenantId, req.supplierId());
        if (!"ACTIVE".equals(supplier.getSupplierStatus())) {
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_INACTIVE);
        }
        validateContract(tenantId, req.contractId(), req.supplierId());
        stateMachineEngine.assertTransition(REQUEST_SM, "APPROVED", "CONVERTED");

        List<PurchaseRequestItem> prItems = requestItemsOf(tenantId, requestId);
        if (prItems.isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_ITEM_INVALID);
        }

        PurchaseOrder order = new PurchaseOrder();
        order.setTenantId(tenantId);
        order.setPoNo(numberGenerator.generate("PO"));
        order.setPrId(requestId);
        order.setSupplierId(req.supplierId());
        order.setContractId(req.contractId());
        order.setPoStatus("DRAFT");
        order.setOrderAmount(pr.getTotalAmount());
        order.setCurrencyCode(pr.getCurrencyCode());
        order.setEta(req.eta());
        order.setRemark(req.remark());
        mapper.insert(order);

        for (PurchaseRequestItem src : prItems) {
            PurchaseOrderItem line = new PurchaseOrderItem();
            line.setTenantId(tenantId);
            line.setPoId(order.getId());
            line.setSku(src.getSku());
            line.setItemName(src.getItemName());
            line.setQty(src.getQty());
            line.setUnitPrice(src.getUnitPrice());
            line.setAmount(src.getAmount());
            line.setReceivedQty(BigDecimal.ZERO);
            line.setQualityStatus("PENDING");
            line.setUom(src.getUom());
            itemMapper.insert(line);
        }

        pr.setRequestStatus("CONVERTED");
        pr.setPoId(order.getId());
        int updated = requestMapper.update(pr, new LambdaUpdateWrapper<PurchaseRequest>()
                .eq(PurchaseRequest::getId, requestId)
                .eq(PurchaseRequest::getTenantId, tenantId)
                .eq(PurchaseRequest::getRequestStatus, "APPROVED"));
        if (updated == 0) {
            throw new ProcurementException(ProcurementErrorCode.REQUEST_STATE_INVALID, "并发冲突");
        }

        eventBus.publish(ProcurementEvent.of(ProcurementEvent.PU_CONVERTED, tenantId, requestId,
                "CONVERTED", pr.getTotalAmount(), "convert to " + order.getPoNo()));
        eventBus.publish(ProcurementEvent.of(ProcurementEvent.PO_CREATED, tenantId, order.getId(),
                "DRAFT", order.getOrderAmount(), "from PR " + pr.getPrNo()));
        return toView(order, itemsOf(tenantId, order.getId()));
    }

    @Override
    @Transactional
    public ProcurementDtos.OrderView submit(Long tenantId, Long orderId) {
        return transition(tenantId, orderId, "submit", "PENDING_CONFIRM",
                ProcurementEvent.PO_SUBMITTED, o -> {}, null);
    }

    @Override
    @Transactional
    public ProcurementDtos.OrderView confirm(Long tenantId, Long orderId) {
        return transition(tenantId, orderId, "confirm", "CONFIRMED",
                ProcurementEvent.PO_CONFIRMED, o -> {}, null);
    }

    @Override
    @Transactional
    public ProcurementDtos.OrderView cancel(Long tenantId, Long orderId,
                                            ProcurementDtos.CancelRequest req) {
        if (req == null || req.reason() == null || req.reason().isBlank()) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "取消原因必填");
        }
        PurchaseOrder row = require(tenantId, orderId);
        if (!CANCELLABLE.contains(row.getPoStatus())) {
            throw new ProcurementException(ProcurementErrorCode.ORDER_STATE_INVALID,
                    "仅草稿/待确认可取消，当前=" + row.getPoStatus());
        }
        return transition(tenantId, orderId, "cancel", "CANCELLED",
                ProcurementEvent.PO_CANCELLED, o -> o.setCancelReason(req.reason()), req.reason());
    }

    @Override
    @Transactional
    public ProcurementDtos.OrderView receive(Long tenantId, Long orderId,
                                             ProcurementDtos.ReceiveRequest req) {
        if (req == null || req.lines() == null || req.lines().isEmpty()) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "收货明细不能为空");
        }
        PurchaseOrder row = require(tenantId, orderId);
        String from = row.getPoStatus();
        if (!"CONFIRMED".equals(from) && !"PARTIAL_RECEIVED".equals(from)) {
            throw new ProcurementException(ProcurementErrorCode.ORDER_STATE_INVALID,
                    "仅已确认订单可收货，当前=" + from);
        }
        List<PurchaseOrderItem> items = itemsOf(tenantId, orderId);
        for (ProcurementDtos.ReceiveLine line : req.lines()) {
            PurchaseOrderItem item = items.stream()
                    .filter(i -> i.getSku().equals(line.sku()))
                    .findFirst()
                    .orElseThrow(() -> new ProcurementException(
                            ProcurementErrorCode.PARAM_INVALID, "未知 SKU: " + line.sku()));
            if (line.qty() == null || line.qty().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "收货数量必须大于 0");
            }
            String quality = line.qualityStatus() == null || line.qualityStatus().isBlank()
                    ? "QUALIFIED" : line.qualityStatus();
            if (!QUALITY.contains(quality)) {
                throw new ProcurementException(ProcurementErrorCode.QUALITY_STATUS_INVALID, quality);
            }
            BigDecimal oldReceived = item.getReceivedQty() == null ? BigDecimal.ZERO : item.getReceivedQty();
            BigDecimal newReceived = oldReceived.add(line.qty());
            if (newReceived.compareTo(item.getQty()) > 0) {
                throw new ProcurementException(ProcurementErrorCode.RECEIVE_QTY_EXCEEDED,
                        "sku=" + line.sku() + ", received=" + newReceived + ", ordered=" + item.getQty());
            }
            item.setReceivedQty(newReceived);
            item.setQualityStatus(quality);
            item.setRemark(line.remark());
            int updated = itemMapper.update(item, new LambdaUpdateWrapper<PurchaseOrderItem>()
                    .eq(PurchaseOrderItem::getId, item.getId())
                    .eq(PurchaseOrderItem::getTenantId, tenantId)
                    .eq(PurchaseOrderItem::getReceivedQty, oldReceived));
            if (updated == 0) {
                throw new ProcurementException(ProcurementErrorCode.ORDER_STATE_INVALID, "收货并发冲突");
            }
        }

        boolean allReceived = items.stream()
                .allMatch(i -> i.getReceivedQty() != null && i.getQty() != null
                        && i.getReceivedQty().compareTo(i.getQty()) >= 0);
        String to = allReceived ? "RECEIVED" : "PARTIAL_RECEIVED";
        stateMachineEngine.assertTransition(ORDER_SM, from, to);
        row.setPoStatus(to);
        if (allReceived) row.setReceivedAt(LocalDateTime.now());
        cas(tenantId, orderId, from, row);

        if (allReceived) {
            inventoryReceiptPort.receive(tenantId, orderId, items.stream()
                    .map(i -> new InventoryReceiptPort.ReceiptLine(
                            i.getSku(), i.getReceivedQty(), i.getQualityStatus()))
                    .toList());
            payablePort.accrue(tenantId, orderId, row.getOrderAmount(), row.getCurrencyCode());
        }
        String eventType = allReceived ? ProcurementEvent.PO_RECEIVED : ProcurementEvent.PO_PARTIAL;
        eventBus.publish(ProcurementEvent.of(eventType, tenantId, orderId, to,
                row.getOrderAmount(), req.remark()));
        return toView(row, items);
    }

    @Override
    @Transactional
    public ProcurementDtos.OrderView close(Long tenantId, Long orderId) {
        PurchaseOrder row = require(tenantId, orderId);
        if (!"RECEIVED".equals(row.getPoStatus())) {
            throw new ProcurementException(ProcurementErrorCode.ORDER_STATE_INVALID,
                    "仅全部到货订单可关单，当前=" + row.getPoStatus());
        }
        return transition(tenantId, orderId, "close", "CLOSED",
                ProcurementEvent.PO_CLOSED, o -> {}, null);
    }

    @Override
    public ProcurementDtos.OrderView get(Long tenantId, Long orderId) {
        PurchaseOrder row = require(tenantId, orderId);
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    public List<ProcurementDtos.OrderView> listBySupplier(Long tenantId, Long supplierId, String status) {
        return mapper.selectList(new LambdaQueryWrapper<PurchaseOrder>()
                        .eq(PurchaseOrder::getTenantId, tenantId)
                        .eq(supplierId != null, PurchaseOrder::getSupplierId, supplierId)
                        .eq(status != null && !status.isBlank(), PurchaseOrder::getPoStatus, status)
                        .orderByDesc(PurchaseOrder::getId))
                .stream().map(o -> toView(o, itemsOf(tenantId, o.getId()))).toList();
    }

    private ProcurementDtos.OrderView transition(Long tenantId, Long orderId, String action,
                                                  String to, String eventType,
                                                  Consumer<PurchaseOrder> mutator, String reason) {
        PurchaseOrder row = require(tenantId, orderId);
        String from = row.getPoStatus();
        stateMachineEngine.assertTransition(ORDER_SM, from, to);
        mutator.accept(row);
        row.setPoStatus(to);
        cas(tenantId, orderId, from, row);
        eventBus.publish(ProcurementEvent.of(eventType, tenantId, orderId, to,
                row.getOrderAmount(), reason));
        return toView(row, itemsOf(tenantId, orderId));
    }

    private void cas(Long tenantId, Long orderId, String from, PurchaseOrder row) {
        int updated = mapper.update(row, new LambdaUpdateWrapper<PurchaseOrder>()
                .eq(PurchaseOrder::getId, orderId)
                .eq(PurchaseOrder::getTenantId, tenantId)
                .eq(PurchaseOrder::getPoStatus, from));
        if (updated == 0) {
            throw new ProcurementException(ProcurementErrorCode.ORDER_STATE_INVALID, "并发冲突");
        }
    }

    private PurchaseOrder require(Long tenantId, Long orderId) {
        PurchaseOrder row = mapper.selectOne(new LambdaQueryWrapper<PurchaseOrder>()
                .eq(PurchaseOrder::getTenantId, tenantId)
                .eq(PurchaseOrder::getId, orderId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.ORDER_NOT_FOUND);
        return row;
    }

    private PurchaseRequest requireRequest(Long tenantId, Long requestId) {
        PurchaseRequest row = requestMapper.selectOne(new LambdaQueryWrapper<PurchaseRequest>()
                .eq(PurchaseRequest::getTenantId, tenantId)
                .eq(PurchaseRequest::getId, requestId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.REQUEST_NOT_FOUND);
        return row;
    }

    private PurchaseSupplier requireSupplier(Long tenantId, Long supplierId) {
        PurchaseSupplier row = supplierMapper.selectOne(new LambdaQueryWrapper<PurchaseSupplier>()
                .eq(PurchaseSupplier::getTenantId, tenantId)
                .eq(PurchaseSupplier::getId, supplierId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.SUPPLIER_NOT_FOUND);
        return row;
    }

    private void validateContract(Long tenantId, Long contractId, Long supplierId) {
        if (contractId == null) return;
        PurchaseContract contract = contractMapper.selectOne(new LambdaQueryWrapper<PurchaseContract>()
                .eq(PurchaseContract::getTenantId, tenantId)
                .eq(PurchaseContract::getId, contractId)
                .last("LIMIT 1"));
        if (contract == null) throw new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_FOUND);
        if (!"ACTIVE".equals(contract.getContractStatus())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_INACTIVE);
        }
        if (!supplierId.equals(contract.getSupplierId())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_SUPPLIER_MISMATCH);
        }
        LocalDate today = LocalDate.now();
        if (contract.getValidFrom() != null && today.isBefore(contract.getValidFrom())
                || contract.getValidTo() != null && today.isAfter(contract.getValidTo())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_INACTIVE, "合同不在有效期内");
        }
        // 4.51：版本化合同须有生效且双签齐备的版本；存量无版本合同放行。
        contractVersionService.assertActiveSigned(tenantId, contractId);
    }

    private List<PurchaseRequestItem> requestItemsOf(Long tenantId, Long requestId) {
        return requestItemMapper.selectList(new LambdaQueryWrapper<PurchaseRequestItem>()
                .eq(PurchaseRequestItem::getTenantId, tenantId)
                .eq(PurchaseRequestItem::getPrId, requestId)
                .orderByAsc(PurchaseRequestItem::getId));
    }

    private List<PurchaseOrderItem> itemsOf(Long tenantId, Long orderId) {
        return itemMapper.selectList(new LambdaQueryWrapper<PurchaseOrderItem>()
                .eq(PurchaseOrderItem::getTenantId, tenantId)
                .eq(PurchaseOrderItem::getPoId, orderId)
                .orderByAsc(PurchaseOrderItem::getId));
    }

    private ProcurementDtos.OrderView toView(PurchaseOrder o, List<PurchaseOrderItem> items) {
        List<ProcurementDtos.OrderItemView> views = items.stream()
                .map(i -> new ProcurementDtos.OrderItemView(i.getId(), i.getSku(), i.getItemName(),
                        i.getQty(), i.getUnitPrice(), i.getAmount(), i.getReceivedQty(),
                        i.getQualityStatus(), i.getUom(), i.getRemark()))
                .toList();
        return new ProcurementDtos.OrderView(o.getId(), o.getPoNo(), o.getPrId(), o.getSupplierId(),
                o.getContractId(), o.getPoStatus(), o.getOrderAmount(), o.getCurrencyCode(),
                o.getEta(), o.getReceivedAt(), o.getCancelReason(), o.getRemark(), views);
    }
}
