package com.lumen.reverse.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.reverse.ReverseErrorCode;
import com.lumen.reverse.ReverseException;
import com.lumen.reverse.dto.ReverseDtos;
import com.lumen.reverse.entity.ReturnInspection;
import com.lumen.reverse.entity.ReturnOrder;
import com.lumen.reverse.entity.ReturnOrderItem;
import com.lumen.reverse.entity.ReturnRequest;
import com.lumen.reverse.event.ReverseEvent;
import com.lumen.reverse.mapper.ReturnInspectionMapper;
import com.lumen.reverse.mapper.ReturnOrderItemMapper;
import com.lumen.reverse.mapper.ReturnOrderMapper;
import com.lumen.reverse.mapper.ReturnRequestMapper;
import com.lumen.reverse.service.InventoryPort;
import com.lumen.reverse.service.ReturnOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 逆向单服务实现. */
@Service
@RequiredArgsConstructor
public class ReturnOrderServiceImpl implements ReturnOrderService {
    private static final String SM = "RETURN_ORDER";
    private static final String PENDING_RECEIVE = "PENDING_RECEIVE";
    private static final Map<String, String> RESULT_TO_STATE = Map.of(
            "SELLABLE", "RESTOCKED", "REPAIRABLE", "REPAIRED",
            "REFURBISHABLE", "REPAIRED", "SCRAP", "SCRAPPED");
    private static final Map<String, String> RESULT_TO_EVENT = Map.of(
            "SELLABLE", ReverseEvent.RV_RESTOCK, "REPAIRABLE", ReverseEvent.RV_REPAIR,
            "REFURBISHABLE", ReverseEvent.RV_REPAIR, "SCRAP", ReverseEvent.RV_SCRAP);
    private static final Map<String, String> RESULT_TO_DISPOSITION = Map.of(
            "SELLABLE", "RESTOCK", "REPAIRABLE", "REPAIR",
            "REFURBISHABLE", "REFURBISH", "SCRAP", "SCRAP");

    private final ReturnOrderMapper mapper;
    private final ReturnOrderItemMapper itemMapper;
    private final ReturnInspectionMapper inspectionMapper;
    private final ReturnRequestMapper requestMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;
    private final InventoryPort inventoryPort;

    @Override
    @Transactional
    public ReverseDtos.OrderView generate(Long tenantId, Long requestId) {
        ReturnOrder existing = mapper.selectOne(new LambdaQueryWrapper<ReturnOrder>()
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getRequestRef, requestId)
                .last("LIMIT 1"));
        if (existing != null) return toView(existing, itemsOf(tenantId, existing.getId()));

        ReturnRequest request = requestMapper.selectOne(new LambdaQueryWrapper<ReturnRequest>()
                .eq(ReturnRequest::getTenantId, tenantId)
                .eq(ReturnRequest::getId, requestId)
                .last("LIMIT 1"));
        if (request == null) throw new ReverseException(ReverseErrorCode.REQUEST_NOT_FOUND);

        ReturnOrder row = new ReturnOrder();
        row.setTenantId(tenantId);
        row.setReturnOrderNo(numberGenerator.generate("RTN"));
        row.setRequestRef(requestId);
        row.setOriginType(request.getReturnType());
        row.setReturnOrderStatus(PENDING_RECEIVE);
        mapper.insert(row);

        request.setReturnOrderId(row.getId());
        requestMapper.updateById(request);
        // rv.executing 由 T3 dispatch 发布，此处不重复发布
        return toView(row, List.of());
    }

    @Override
    @Transactional
    public ReverseDtos.OrderView receive(Long tenantId, Long orderId, ReverseDtos.ReceiveRequest req) {
        ReturnOrder row = require(tenantId, orderId);
        String from = row.getReturnOrderStatus();
        stateMachineEngine.assertTransition(SM, from, "RECEIVED");

        if (req != null && req.items() != null) {
            for (ReverseDtos.ReceiveItem it : req.items()) {
                if (it.qty() == null || it.qty().compareTo(BigDecimal.ZERO) < 0) {
                    throw new ReverseException(ReverseErrorCode.ITEM_QTY_INVALID);
                }
                ReturnOrderItem item = new ReturnOrderItem();
                item.setTenantId(tenantId);
                item.setReturnOrderId(orderId);
                item.setSku(it.sku());
                item.setQty(it.qty());
                item.setBatchNo(it.batchNo());
                itemMapper.insert(item);
            }
        }
        row.setReturnOrderStatus("RECEIVED");
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnOrder>()
                .eq(ReturnOrder::getId, orderId)
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getReturnOrderStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        eventBus.publish(ReverseEvent.of(ReverseEvent.RV_RECEIVED, tenantId, orderId,
                requestOf(tenantId, orderId), "received"));
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    @Transactional
    public ReverseDtos.OrderView inspect(Long tenantId, Long orderId, Long inspectedBy) {
        ReturnOrder row = require(tenantId, orderId);
        String from = row.getReturnOrderStatus();
        stateMachineEngine.assertTransition(SM, from, "INSPECTING");
        row.setReturnOrderStatus("INSPECTING");
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnOrder>()
                .eq(ReturnOrder::getId, orderId)
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getReturnOrderStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        eventBus.publish(ReverseEvent.of(ReverseEvent.RV_INSPECTING, tenantId, orderId,
                requestOf(tenantId, orderId), "inspecting"));
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    @Transactional
    public ReverseDtos.OrderView dispose(Long tenantId, Long orderId, ReverseDtos.DisposeRequest req) {
        if (req == null || req.result() == null || !RESULT_TO_STATE.containsKey(req.result())) {
            throw new ReverseException(ReverseErrorCode.INSPECTION_REQUIRED, "result=" +
                    (req == null ? null : req.result()));
        }
        ReturnOrder row = require(tenantId, orderId);
        String from = row.getReturnOrderStatus();
        String to = RESULT_TO_STATE.get(req.result());
        stateMachineEngine.assertTransition(SM, from, to);

        ReturnInspection ins = new ReturnInspection();
        ins.setTenantId(tenantId);
        ins.setReturnOrderId(orderId);
        ins.setInspectedBy(req.inspectedBy());
        ins.setResult(req.result());
        ins.setDisposition(req.disposition() != null ? req.disposition() : RESULT_TO_DISPOSITION.get(req.result()));
        ins.setRemark(req.remark());
        inspectionMapper.insert(ins);

        if (req.items() != null) {
            for (ReverseDtos.DisposeItem it : req.items()) {
                if (it.processedQty() != null && it.processedQty().compareTo(BigDecimal.ZERO) < 0) {
                    throw new ReverseException(ReverseErrorCode.ITEM_QTY_INVALID);
                }
                LambdaUpdateWrapper<ReturnOrderItem> uw = new LambdaUpdateWrapper<ReturnOrderItem>()
                        .eq(ReturnOrderItem::getTenantId, tenantId)
                        .eq(ReturnOrderItem::getReturnOrderId, orderId)
                        .eq(ReturnOrderItem::getSku, it.sku());
                ReturnOrderItem patch = new ReturnOrderItem();
                patch.setProcessedQty(it.processedQty());
                patch.setDisposition(it.disposition());
                itemMapper.update(patch, uw);
            }
        }

        row.setReturnOrderStatus(to);
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnOrder>()
                .eq(ReturnOrder::getId, orderId)
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getReturnOrderStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");

        String disposition = RESULT_TO_DISPOSITION.get(req.result());
        inventoryPort.applyDisposition(tenantId, orderId, disposition);
        eventBus.publish(ReverseEvent.of(RESULT_TO_EVENT.get(req.result()), tenantId, orderId,
                requestOf(tenantId, orderId), "disposed:" + req.result()));
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    public ReverseDtos.OrderView get(Long tenantId, Long orderId) {
        ReturnOrder row = require(tenantId, orderId);
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    public List<ReverseDtos.OrderView> listByRequest(Long tenantId, Long requestId) {
        return mapper.selectList(new LambdaQueryWrapper<ReturnOrder>()
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getRequestRef, requestId)
                .orderByDesc(ReturnOrder::getId))
                .stream().map(o -> toView(o, itemsOf(tenantId, o.getId()))).toList();
    }

    @Override
    public List<ReverseDtos.OrderView> list(Long tenantId, String status, Long requestId) {
        String s = status == null || status.isBlank() ? null : status.trim();
        return mapper.selectList(new LambdaQueryWrapper<ReturnOrder>()
                        .eq(ReturnOrder::getTenantId, tenantId)
                        .eq(requestId != null, ReturnOrder::getRequestRef, requestId)
                        .eq(s != null, ReturnOrder::getReturnOrderStatus, s)
                        .orderByDesc(ReturnOrder::getId))
                .stream().map(o -> toView(o, itemsOf(tenantId, o.getId()))).toList();
    }

    @Override
    @Transactional
    public ReverseDtos.OrderView close(Long tenantId, Long orderId) {
        ReturnOrder row = require(tenantId, orderId);
        String from = row.getReturnOrderStatus();
        stateMachineEngine.assertTransition(SM, from, "CLOSED");
        row.setReturnOrderStatus("CLOSED");
        int updated = mapper.update(row, new LambdaUpdateWrapper<ReturnOrder>()
                .eq(ReturnOrder::getId, orderId)
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getReturnOrderStatus, from));
        if (updated == 0) throw new ReverseException(ReverseErrorCode.STATE_TRANSITION_INVALID, "并发冲突");
        eventBus.publish(ReverseEvent.of(ReverseEvent.RV_CLOSED, tenantId, orderId,
                requestOf(tenantId, orderId), "order closed"));
        return toView(row, itemsOf(tenantId, orderId));
    }

    @Override
    public List<ReverseDtos.InspectionView> inspections(Long tenantId, Long orderId) {
        require(tenantId, orderId);
        return inspectionMapper.selectList(new LambdaQueryWrapper<ReturnInspection>()
                        .eq(ReturnInspection::getTenantId, tenantId)
                        .eq(ReturnInspection::getReturnOrderId, orderId)
                        .orderByAsc(ReturnInspection::getId))
                .stream()
                .map(i -> new ReverseDtos.InspectionView(i.getId(), i.getReturnOrderId(),
                        i.getInspectedBy(), i.getResult(), i.getDisposition(), i.getRemark()))
                .toList();
    }

    private ReturnOrder require(Long tenantId, Long orderId) {
        ReturnOrder row = mapper.selectOne(new LambdaQueryWrapper<ReturnOrder>()
                .eq(ReturnOrder::getTenantId, tenantId)
                .eq(ReturnOrder::getId, orderId)
                .last("LIMIT 1"));
        if (row == null) throw new ReverseException(ReverseErrorCode.RETURN_ORDER_NOT_FOUND);
        return row;
    }

    private Long requestOf(Long tenantId, Long orderId) {
        ReturnOrder o = require(tenantId, orderId);
        return o.getRequestRef();
    }

    private List<ReturnOrderItem> itemsOf(Long tenantId, Long orderId) {
        return itemMapper.selectList(new LambdaQueryWrapper<ReturnOrderItem>()
                .eq(ReturnOrderItem::getTenantId, tenantId)
                .eq(ReturnOrderItem::getReturnOrderId, orderId)
                .orderByAsc(ReturnOrderItem::getId));
    }

    private ReverseDtos.OrderView toView(ReturnOrder o, List<ReturnOrderItem> items) {
        List<ReverseDtos.ItemView> views = items.stream()
                .map(i -> new ReverseDtos.ItemView(i.getId(), i.getReturnOrderId(), i.getSku(),
                        i.getQty(), i.getBatchNo(), i.getDisposition(), i.getProcessedQty()))
                .toList();
        return new ReverseDtos.OrderView(o.getId(), o.getReturnOrderNo(), o.getRequestRef(),
                o.getOriginType(), o.getReturnOrderStatus(), o.getReturnFreight(),
                o.getRefundAmount(), views);
    }
}
