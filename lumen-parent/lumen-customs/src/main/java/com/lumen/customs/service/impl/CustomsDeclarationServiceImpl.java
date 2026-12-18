package com.lumen.customs.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;
import com.lumen.customs.entity.CustomsDocument;
import com.lumen.customs.event.CustomsEvent;
import com.lumen.customs.mapper.CustomsDeclarationItemMapper;
import com.lumen.customs.mapper.CustomsDeclarationMapper;
import com.lumen.customs.mapper.CustomsDocumentMapper;
import com.lumen.customs.service.CustomsDeclarationService;
import com.lumen.customs.service.CustomsGateway;
import com.lumen.customs.service.CustomsPreCheckHook;
import com.lumen.customs.service.TaxCalculator;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 报关单实现：状态常量与 V50 CUSTOMS seed 逐字一致. */
@Service
@RequiredArgsConstructor
public class CustomsDeclarationServiceImpl implements CustomsDeclarationService {

    public static final String SM_CUSTOMS = "CUSTOMS";
    public static final String DRAFT = "DRAFT";
    public static final String PENDING_DECLARE = "PENDING_DECLARE";
    public static final String DECLARED = "DECLARED";
    public static final String INSPECTING = "INSPECTING";
    public static final String RELEASED = "RELEASED";
    public static final String REJECTED = "REJECTED";
    public static final String CLOSED = "CLOSED";
    public static final String CANCELLED = "CANCELLED";
    public static final String VOIDED = "VOIDED";
    public static final String RETURNED = "RETURNED";
    public static final String INSPECTION_EXCEPTION = "INSPECTION_EXCEPTION";

    private final CustomsDeclarationMapper declarationMapper;
    private final CustomsDeclarationItemMapper itemMapper;
    private final CustomsDocumentMapper documentMapper;
    private final NumberGenerator numberGenerator;
    private final CustomsPreCheckHook preCheckHook;
    private final CustomsGateway gateway;
    private final TaxCalculator taxCalculator;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public CustomsDtos.View create(Long tenantId, CustomsDtos.CreateRequest req) {
        if (tenantId == null || req == null || req.items() == null || req.items().isEmpty()) {
            throw new CustomsException(CustomsErrorCode.PARAM_INVALID, "租户/报关明细不能为空");
        }
        String requestId = req.requestId() == null || req.requestId().isBlank()
                ? UUID.randomUUID().toString() : req.requestId();
        CustomsDeclaration dup = declarationMapper.selectOne(new LambdaQueryWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getTenantId, tenantId)
                .eq(CustomsDeclaration::getRequestId, requestId));
        if (dup != null) return toView(dup);

        CustomsDeclaration row = new CustomsDeclaration();
        row.setTenantId(tenantId);
        row.setDeclarationNo(numberGenerator.generate("DEC"));
        row.setRequestId(requestId);
        row.setOrderId(req.orderId());
        row.setBookingId(req.bookingId());
        row.setBlNo(req.blNo());
        row.setDeclarationType(req.declarationType() == null ? "EXPORT" : req.declarationType());
        row.setTradeMode(req.tradeMode());
        row.setTransportMode(req.transportMode());
        row.setOriginCountry(req.originCountry());
        row.setDestCountry(req.destCountry());
        row.setDeclCompanyId(req.declCompanyId());
        row.setConsignorId(req.consignorId());
        row.setConsigneeId(req.consigneeId());
        row.setTotalDeclValue(req.totalDeclValue());
        row.setCurrencyCode(req.currencyCode());
        row.setExchangeRate(req.exchangeRate());
        row.setDeclarationStatus(DRAFT);
        row.setDocStatus("MISSING");
        row.setInspectionRequired(false);
        row.setComplianceChecked(false);
        row.setGatewayAttempts(0);
        row.setRemark(req.remark());
        declarationMapper.insert(row);

        int i = 1;
        for (CustomsDtos.ItemRequest c : req.items()) {
            CustomsDeclarationItem item = new CustomsDeclarationItem();
            item.setTenantId(tenantId);
            item.setDeclarationId(row.getId());
            item.setItemNo(c.itemNo() == null ? i : c.itemNo());
            item.setHsCode(c.hsCode());
            item.setCargoNameCn(c.cargoNameCn());
            item.setCargoNameEn(c.cargoNameEn());
            item.setBrand(c.brand());
            item.setModel(c.model());
            item.setSpecs(c.specs());
            item.setQty(nz(c.qty()));
            item.setUnit(c.unit());
            item.setUnitPrice(c.unitPrice());
            item.setTotalValue(c.totalValue() == null && c.unitPrice() != null
                    ? c.qty().multiply(c.unitPrice()) : c.totalValue());
            item.setCurrencyCode(c.currencyCode());
            item.setOriginCountry(c.originCountry());
            item.setDocNo(c.docNo());
            item.setRegulationDocRequired(false);
            item.setRegulationCheckResult("PENDING");
            itemMapper.insert(item);
            i++;
        }
        if (req.documents() != null) {
            for (CustomsDtos.DocumentRequest d : req.documents()) {
                CustomsDocument doc = new CustomsDocument();
                doc.setTenantId(tenantId);
                doc.setDeclarationId(row.getId());
                doc.setDocType(d.docType());
                doc.setDocNo(d.docNo());
                doc.setIssueDate(d.issueDate());
                doc.setFileId(d.fileId());
                doc.setVerifyStatus("PENDING");
                documentMapper.insert(doc);
            }
        }
        return toView(row);
    }

    @Override
    public CustomsDtos.View get(Long tenantId, Long declarationId) {
        return toView(require(tenantId, declarationId));
    }

    @Override
    @Transactional
    public CustomsDtos.View preSubmit(Long tenantId, Long declarationId) {
        CustomsDeclaration row = require(tenantId, declarationId);
        List<CustomsDeclarationItem> items = itemsOf(row);
        List<String> results = preCheckHook.validate(row, items);
        items.forEach(itemMapper::updateById);

        row.setPreclassifyHsCode(items.get(0).getHsCode());
        row.setPreclassifyResult(String.join(";", results));
        row.setComplianceChecked(true);
        row.setComplianceResult("PASS");
        transition(row, DRAFT, PENDING_DECLARE);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, DRAFT)
                .set(CustomsDeclaration::getDeclarationStatus, PENDING_DECLARE)
                .set(CustomsDeclaration::getPreclassifyHsCode, row.getPreclassifyHsCode())
                .set(CustomsDeclaration::getPreclassifyResult, row.getPreclassifyResult())
                .set(CustomsDeclaration::getComplianceChecked, true)
                .set(CustomsDeclaration::getComplianceResult, "PASS")));
        publish(row, CustomsEvent.PRE_SUBMIT, "PRECHECK_PASS");
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View submit(Long tenantId, Long declarationId) {
        CustomsDeclaration row = require(tenantId, declarationId);
        if (!PENDING_DECLARE.equals(row.getDeclarationStatus())) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有待申报可提交申报");
        }
        CustomsDtos.GatewayAck ack = gateway.submit(row.getDeclarationNo(), row.getRequestId());
        if (ack == null || !Boolean.TRUE.equals(ack.accepted())) {
            throw new CustomsException(CustomsErrorCode.GATEWAY_REJECTED, "单一窗口未受理");
        }

        BigDecimal totalTax = BigDecimal.ZERO;
        for (CustomsDeclarationItem item : itemsOf(row)) {
            BigDecimal tax = taxCalculator.calculate(row, item);
            item.setTaxAmount(tax);
            itemMapper.updateById(item);
            totalTax = totalTax.add(tax);
        }
        row.setCustomsNo(ack.customsNo());
        row.setDeclareAt(LocalDateTime.now());
        row.setTotalTax(totalTax);
        row.setGatewayAttempts((row.getGatewayAttempts() == null ? 0 : row.getGatewayAttempts()) + 1);
        transition(row, PENDING_DECLARE, DECLARED);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, PENDING_DECLARE)
                .set(CustomsDeclaration::getDeclarationStatus, DECLARED)
                .set(CustomsDeclaration::getCustomsNo, row.getCustomsNo())
                .set(CustomsDeclaration::getDeclareAt, row.getDeclareAt())
                .set(CustomsDeclaration::getTotalTax, totalTax)
                .set(CustomsDeclaration::getGatewayAttempts, row.getGatewayAttempts())));
        publish(row, CustomsEvent.SUBMITTED, row.getCustomsNo());
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View inspect(Long tenantId, Long declarationId, String result) {
        CustomsDeclaration row = require(tenantId, declarationId);
        row.setInspectionRequired(true);
        row.setInspectionResult(result);
        transition(row, DECLARED, INSPECTING);
        requireUpdated(updateStatus(row, DECLARED));
        publish(row, CustomsEvent.INSPECTING, result);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View release(Long tenantId, Long declarationId) {
        CustomsDeclaration row = require(tenantId, declarationId);
        String from = row.getDeclarationStatus();
        if (!DECLARED.equals(from) && !INSPECTING.equals(from)) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有已申报/查验中可放行");
        }
        row.setReleaseAt(LocalDateTime.now());
        transition(row, from, RELEASED);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, from)
                .set(CustomsDeclaration::getDeclarationStatus, RELEASED)
                .set(CustomsDeclaration::getReleaseAt, row.getReleaseAt())));
        publish(row, CustomsEvent.RELEASED, "CUSTOMS_RELEASED");
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View reject(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        row.setRemark(reason);
        transition(row, DECLARED, REJECTED);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, DECLARED)
                .set(CustomsDeclaration::getDeclarationStatus, REJECTED)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.REJECTED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View close(Long tenantId, Long declarationId) {
        CustomsDeclaration row = require(tenantId, declarationId);
        transition(row, RELEASED, CLOSED);
        requireUpdated(updateStatus(row, RELEASED));
        publish(row, CustomsEvent.CLOSED, "CLOSED");
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View cancel(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        String from = row.getDeclarationStatus();
        if (!DECLARED.equals(from) && !RELEASED.equals(from)) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有已申报/已放行可退关");
        }
        row.setRemark(reason);
        transition(row, from, CANCELLED);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, from)
                .set(CustomsDeclaration::getDeclarationStatus, CANCELLED)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.CANCELLED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View voided(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        row.setRemark(reason);
        transition(row, DRAFT, VOIDED);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, DRAFT)
                .set(CustomsDeclaration::getDeclarationStatus, VOIDED)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.VOIDED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View returnToDraft(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        String from = row.getDeclarationStatus();
        if (!DRAFT.equals(from) && !RETURNED.equals(from)) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有草稿/退回可编辑");
        }
        String to = DRAFT.equals(from) ? RETURNED : DRAFT;
        row.setRemark(reason);
        transition(row, from, to);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, from)
                .set(CustomsDeclaration::getDeclarationStatus, to)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.RETURNED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View redraft(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        if (!RETURNED.equals(row.getDeclarationStatus())) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有已退回可重新编辑");
        }
        row.setRemark(reason);
        transition(row, RETURNED, DRAFT);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, RETURNED)
                .set(CustomsDeclaration::getDeclarationStatus, DRAFT)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.RETURNED, reason);
        return toView(row);
    }

    @Override
    @Transactional
    public CustomsDtos.View inspectException(Long tenantId, Long declarationId, String reason) {
        CustomsDeclaration row = require(tenantId, declarationId);
        if (!INSPECTING.equals(row.getDeclarationStatus())) {
            throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "只有查验中可登记查验异常");
        }
        row.setInspectionResult(reason);
        row.setRemark(reason);
        transition(row, INSPECTING, INSPECTION_EXCEPTION);
        requireUpdated(declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, INSPECTING)
                .set(CustomsDeclaration::getDeclarationStatus, INSPECTION_EXCEPTION)
                .set(CustomsDeclaration::getInspectionResult, reason)
                .set(CustomsDeclaration::getRemark, reason)));
        publish(row, CustomsEvent.INSPECTION_EXCEPTION, reason);
        return toView(row);
    }

    @Override
    public List<CustomsDtos.View> listByOrder(Long tenantId, Long orderId) {
        return declarationMapper.selectList(new LambdaQueryWrapper<CustomsDeclaration>()
                        .eq(CustomsDeclaration::getTenantId, tenantId)
                        .eq(CustomsDeclaration::getOrderId, orderId)
                        .orderByDesc(CustomsDeclaration::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public List<CustomsDtos.View> list(Long tenantId, String status, Long orderId) {
        String st = status == null || status.isBlank() ? null : status.trim();
        return declarationMapper.selectList(new LambdaQueryWrapper<CustomsDeclaration>()
                        .eq(CustomsDeclaration::getTenantId, tenantId)
                        .eq(st != null, CustomsDeclaration::getDeclarationStatus, st)
                        .eq(orderId != null, CustomsDeclaration::getOrderId, orderId)
                        .orderByDesc(CustomsDeclaration::getId))
                .stream().map(this::toView).toList();
    }

    private int updateStatus(CustomsDeclaration row, String from) {
        return declarationMapper.update(null, new LambdaUpdateWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getId, row.getId())
                .eq(CustomsDeclaration::getDeclarationStatus, from)
                .set(CustomsDeclaration::getDeclarationStatus, row.getDeclarationStatus())
                .set(CustomsDeclaration::getInspectionRequired, row.getInspectionRequired())
                .set(CustomsDeclaration::getInspectionResult, row.getInspectionResult()));
    }

    private void transition(CustomsDeclaration row, String from, String to) {
        stateMachineEngine.assertTransition(SM_CUSTOMS, from, to);
        row.setDeclarationStatus(to);
    }

    private void publish(CustomsDeclaration row, String eventType, String reason) {
        eventBus.publish(CustomsEvent.of(eventType, row.getTenantId(), row.getId(),
                row.getOrderId(), row.getPreclassifyHsCode(), reason));
    }

    private CustomsDeclaration require(Long tenantId, Long id) {
        CustomsDeclaration row = declarationMapper.selectOne(new LambdaQueryWrapper<CustomsDeclaration>()
                .eq(CustomsDeclaration::getTenantId, tenantId).eq(CustomsDeclaration::getId, id));
        if (row == null) throw new CustomsException(CustomsErrorCode.NOT_FOUND);
        return row;
    }

    private List<CustomsDeclarationItem> itemsOf(CustomsDeclaration row) {
        return itemMapper.selectList(new LambdaQueryWrapper<CustomsDeclarationItem>()
                .eq(CustomsDeclarationItem::getTenantId, row.getTenantId())
                .eq(CustomsDeclarationItem::getDeclarationId, row.getId())
                .orderByAsc(CustomsDeclarationItem::getItemNo));
    }

    private CustomsDtos.View toView(CustomsDeclaration row) {
        List<CustomsDtos.ItemView> items = itemsOf(row).stream()
                .map(i -> new CustomsDtos.ItemView(i.getItemNo(), i.getHsCode(), i.getCargoNameCn(),
                        i.getQty(), i.getUnit(), i.getTotalValue(), i.getRegulationDoc(),
                        i.getDocNo(), i.getTaxAmount()))
                .toList();
        return new CustomsDtos.View(row.getId(), row.getDeclarationNo(), row.getCustomsNo(),
                row.getOrderId(), row.getDeclarationType(), row.getDeclarationStatus(),
                row.getTotalDeclValue(), row.getTotalTax(), row.getDocStatus(), row.getRequestId(),
                row.getDeclareAt(), row.getReleaseAt(), row.getRemark(), items);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static void requireUpdated(int n) {
        if (n == 0) throw new CustomsException(CustomsErrorCode.STATE_TRANSITION_INVALID, "报关状态 CAS 未命中");
    }
}
