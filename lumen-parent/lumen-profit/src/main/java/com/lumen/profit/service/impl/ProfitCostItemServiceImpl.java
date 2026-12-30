package com.lumen.profit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.profit.ProfitConstants;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.OrderCostItem;
import com.lumen.profit.entity.ProfitOrderRow;
import com.lumen.profit.entity.ProfitSegmentRow;
import com.lumen.profit.event.ProfitEvent;
import com.lumen.profit.mapper.OrderCostItemMapper;
import com.lumen.profit.mapper.ProfitViewMapper;
import com.lumen.profit.service.ProfitCalculator;
import com.lumen.profit.service.ProfitCostItemService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 订单成本归集服务实现（4.56）. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfitCostItemServiceImpl implements ProfitCostItemService {

    private final OrderCostItemMapper costMapper;
    private final ProfitViewMapper viewMapper;
    private final NumberGenerator numberGenerator;
    private final EventBus eventBus;

    @Override
    public PageResult<ProfitDtos.CostItemVO> page(long pageNum, long pageSize, Long orderId, String costType) {
        Page<OrderCostItem> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<OrderCostItem> qw = new LambdaQueryWrapper<>();
        if (orderId != null) {
            qw.eq(OrderCostItem::getOrderId, orderId);
        }
        if (costType != null && !costType.isBlank()) {
            qw.eq(OrderCostItem::getCostType, costType.trim());
        }
        qw.orderByDesc(OrderCostItem::getId);
        Page<OrderCostItem> res = costMapper.selectPage(p, qw);
        List<ProfitDtos.CostItemVO> vos = res.getRecords().stream()
                .map(ProfitCostItemServiceImpl::toVO)
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    @Transactional
    public ProfitDtos.CostItemVO create(ProfitDtos.CreateCostItemRequest req) {
        if (req == null || req.getOrderId() == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "orderId 不能为空");
        }
        String costType = req.getCostType() == null ? null : req.getCostType().trim();
        if (costType == null || !ProfitConstants.COST_TYPES.contains(costType)) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "不支持的成本类型: " + req.getCostType());
        }
        if (req.getAmount() == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "金额不能为空");
        }
        BigDecimal amount = req.getAmount().setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);
        if (amount.signum() <= 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "金额必须大于 0");
        }

        Long tenant = TenantContext.require();
        ProfitOrderRow order = viewMapper.selectOrder(tenant, req.getOrderId());
        if (order == null) {
            throw new ProfitException(ProfitErrorCode.ORDER_NOT_FOUND, "orderId=" + req.getOrderId());
        }
        if (req.getSegmentId() != null) {
            List<ProfitSegmentRow> segments = viewMapper.selectSegments(tenant, req.getOrderId());
            boolean ok = segments != null && segments.stream()
                    .anyMatch(s -> req.getSegmentId().equals(s.getId()));
            if (!ok) {
                throw new ProfitException(ProfitErrorCode.SEGMENT_NOT_FOUND,
                        "segmentId=" + req.getSegmentId());
            }
        }

        String baseCurrency = normalizeCurrency(order.getSettlementCurrency(), "CNY");
        String currency = (req.getCurrencyCode() == null || req.getCurrencyCode().isBlank())
                ? baseCurrency : req.getCurrencyCode().trim().toUpperCase();
        if (!currency.matches("[A-Z]{3}")) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "币种代码非法: " + req.getCurrencyCode());
        }
        BigDecimal rate = req.getExchangeRate() == null ? BigDecimal.ONE : req.getExchangeRate();
        rate = rate.setScale(6, RoundingMode.HALF_UP);
        if (rate.signum() <= 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "汇率必须大于 0");
        }
        if (currency.equals(baseCurrency) && rate.compareTo(BigDecimal.ONE) != 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "同币种汇率必须为 1");
        }
        BigDecimal baseAmount = amount.multiply(rate).setScale(ProfitCalculator.SCALE, RoundingMode.HALF_UP);

        OrderCostItem item = new OrderCostItem();
        item.setTenantId(tenant);
        item.setCostNo(numberGenerator.generate(ProfitConstants.NO_COST));
        item.setOrderId(req.getOrderId());
        item.setSegmentId(req.getSegmentId());
        item.setCostType(costType);
        item.setAmount(amount);
        item.setCurrencyCode(currency);
        item.setExchangeRate(rate);
        item.setBaseAmount(baseAmount);
        item.setRemark(req.getRemark());
        costMapper.insert(item);

        eventBus.publish(ProfitEvent.costRecorded(tenant, item.getId(), item.getOrderId(),
                item.getSegmentId(), costType, baseAmount));
        return toVO(item);
    }

    private static String normalizeCurrency(String raw, String dflt) {
        if (raw == null || raw.isBlank()) {
            return dflt;
        }
        return raw.trim().toUpperCase();
    }

    private static ProfitDtos.CostItemVO toVO(OrderCostItem item) {
        ProfitDtos.CostItemVO vo = new ProfitDtos.CostItemVO();
        BeanUtils.copyProperties(item, vo);
        return vo;
    }
}
