package com.lumen.quotation.listener;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.order.OrderConstants;
import com.lumen.order.dto.CargoRequest;
import com.lumen.order.dto.CreateOrderRequest;
import com.lumen.order.dto.ServiceItemRequest;
import com.lumen.order.dto.OrderView;
import com.lumen.order.service.OrderService;
import com.lumen.quotation.entity.InquiryCargo;
import com.lumen.quotation.entity.Quotation;
import com.lumen.quotation.entity.QuotationItem;
import com.lumen.quotation.event.QuotationEvent;
import com.lumen.quotation.mapper.InquiryCargoMapper;
import com.lumen.quotation.mapper.QuotationItemMapper;
import com.lumen.quotation.mapper.QuotationMapper;
import com.lumen.quotation.service.QuotationConversionFinalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * 报价采纳 → 转委托 listener (4.13 Task 8).
 *
 * <p>幂等双保险：① 先看 {@code t_quotation.converted_order_id}，有值直接返回；
 * ② 回填时 CAS + 唯一键 {@code uk_quotation_order} 兜底并发重复投递。
 * 失败一律抛回 dispatcher 重试，不把报价改成半状态。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QuotationAcceptedListener {
    private final QuotationMapper quotationMapper;
    private final QuotationItemMapper itemMapper;
    private final InquiryCargoMapper cargoMapper;
    private final OrderService orderService;
    private final QuotationConversionFinalizer finalizer;

    @EventListener
    public void onAccepted(QuotationEvent.Accepted event) {
        Long previous = TenantContext.get();
        try {
            TenantContext.set(event.getTenantId());
            Quotation q = quotationMapper.selectById(event.getQuotationId());
            if (q == null) {
                log.warn("quotation.accepted for unknown quotation {} — ignored", event.getQuotationId());
                return;
            }
            if (q.getConvertedOrderId() != null) {
                log.info("quotation {} already converted to order {} — skipped",
                    q.getId(), q.getConvertedOrderId());
                return;
            }
            List<QuotationItem> items = itemMapper.selectList(new LambdaQueryWrapper<QuotationItem>()
                .eq(QuotationItem::getTenantId, event.getTenantId())
                .eq(QuotationItem::getQuotationId, q.getId())
                .orderByAsc(QuotationItem::getId));
            CreateOrderRequest request = new CreateOrderRequest(
                q.getCustomerId(), businessType(q.getType()),
                q.getTradeDirection() == null ? OrderConstants.TD_EXPORT : q.getTradeDirection(),
                q.getIncoterms() == null ? "FOB" : q.getIncoterms(),
                q.getServiceType() == null ? OrderConstants.ST_P2P : q.getServiceType(),
                port(q.getOriginPort()), port(q.getDestPort()), null, q.getEtd(), q.getEta(),
                q.getContainerQty(), q.getContainerType(), null, null, false, null,
                q.getCurrencyCode(), "由报价 " + q.getQuotationNo() + " 转委托",
                toCargo(event.getTenantId(), q.getInquiryId(), q.getCurrencyCode()), toServiceItems(items),
                OrderConstants.SRC_QUOTATION, q.getId());

            OrderView order = orderService.create(request);
            try {
                finalizer.finalize(event.getTenantId(), q.getId(), order.id());
            } catch (DuplicateKeyException dup) {
                Long existing = quotationMapper.selectById(q.getId()).getConvertedOrderId();
                if (!Objects.equals(existing, order.id())) {
                    throw dup;
                }
                log.warn("converted_order_id unique key hit for quotation {}, re-read order {}",
                    q.getId(), existing);
            }
            log.info("quotation {} converted to order {} (tenant={})",
                q.getId(), order.id(), event.getTenantId());
        } finally {
            TenantContext.clear();
            if (previous != null) TenantContext.set(previous);
        }
    }

    private static String businessType(String quoteType) {
        if (quoteType == null) return OrderConstants.BT_OCEAN_FCL;
        return switch (quoteType.toUpperCase()) {
            case "AIR" -> OrderConstants.BT_AIR;
            case "LCL" -> OrderConstants.BT_OCEAN_LCL;
            default -> OrderConstants.BT_OCEAN_FCL;
        };
    }

    private static String port(String value) {
        // t_order.origin_address/dest_address 是字符串；报价里的港口代码直接落这里
        return value;
    }

    /**
     * 4.13 遗留收口：复制询价原始货物，不再合成占位行。
     * 询价没有货物明细（手工报价）时才回退一行占位，保证订单服务「至少一行货物」的前置条件。
     */
    private List<CargoRequest> toCargo(Long tenantId, Long inquiryId, String currency) {
        if (inquiryId == null) return syntheticCargo(currency);
        List<InquiryCargo> rows = cargoMapper.selectList(new LambdaQueryWrapper<InquiryCargo>()
            .eq(InquiryCargo::getTenantId, tenantId)
            .eq(InquiryCargo::getInquiryId, inquiryId)
            .orderByAsc(InquiryCargo::getId));
        if (rows.isEmpty()) return syntheticCargo(currency);
        return rows.stream().map(c -> new CargoRequest(
            c.getCargoNameCn(), c.getCargoNameEn(), c.getHsCode(), c.getPkgType(),
            dbl(c.getQty()), c.getUnit(), dbl(c.getWeightKg()), null, dbl(c.getVolumeCbm()),
            dbl(c.getLengthCm()), dbl(c.getWidthCm()), dbl(c.getHeightCm()),
            Boolean.TRUE.equals(c.getStackable()), dbl(c.getCargoValue()), c.getCurrencyCode(),
            null, null, false, null, null, c.getRemark())).toList();
    }

    private static List<CargoRequest> syntheticCargo(String currency) {
        return List.of(new CargoRequest("报价货物", "Quotation cargo", null, null,
            1.0, null, null, null, null, null, null, null,
            false, null, currency, null, null, false, null, null, null));
    }

    private static List<ServiceItemRequest> toServiceItems(List<QuotationItem> items) {
        return items.stream().map(i -> new ServiceItemRequest(
            allowedFeeType(i.getFeeType()), i.getFeeName(),
            allowedCategory(i.getFeeCategory()), allowedBasis(i.getCalcBasis()),
            dbl(i.getQty()), dbl(i.getUnitPrice()), dbl(i.getAmount()), i.getCurrencyCode(),
            i.getSupplierId(), dbl(i.getCostAmount()), i.getMandatory(), i.getRemark(),
            OrderConstants.SRC_QUOTATION, i.getId())).toList();
    }

    private static String allowedFeeType(String v) {
        if (v != null && OrderConstants.FEE_TYPES.contains(v)) return v;
        return "OTHER";
    }

    private static String allowedCategory(String v) {
        if ("BASE".equalsIgnoreCase(v)) return "FREIGHT";
        if (v != null && OrderConstants.FEE_CATEGORIES.contains(v)) return v;
        return "OTHER";
    }

    private static String allowedBasis(String v) {
        if (v == null) return "PER_SHIPMENT";
        return switch (v.toUpperCase()) {
            case "CONTAINER" -> "PER_CONTAINER";
            case "BOX", "PIECE" -> "PER_BOX";
            case "KG" -> "PER_KG";
            case "CBM" -> "PER_CBM";
            case "PERCENT" -> "PER_CARGO";
            default -> "PER_SHIPMENT";
        };
    }

    private static Double dbl(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }
}
