package com.lumen.profit.service;

import com.lumen.common.api.PageResult;
import com.lumen.profit.dto.ProfitDtos;

/** 分润结算单服务（4.63）：聚合分润明细 → 对账确认 → 付款. */
public interface ProfitSettlementService {

    PageResult<ProfitDtos.SettlementVO> page(long pageNum, long pageSize, String status,
                                             String partnerType, String keyword);

    /** 详情（含结算明细行，按 id 升序）. */
    ProfitDtos.SettlementVO getDetail(Long id);

    /**
     * 创建 DRAFT 结算单：聚合指定合作方在 COMPLETED 快照下的未结算分润明细
     * （snapshotIds 可选过滤；已被未取消结算行占用的明细自动排除）.
     */
    ProfitDtos.SettlementVO create(ProfitDtos.CreateSettlementRequest req, Long operatorId);

    /** 对账确认：DRAFT → CONFIRMED. */
    ProfitDtos.SettlementVO confirm(Long id, Long operatorId);

    /** 登记付款：CONFIRMED → PAID（paymentRef 必填）. */
    ProfitDtos.SettlementVO pay(Long id, ProfitDtos.PaySettlementRequest req, Long operatorId);

    /** 取消结算：DRAFT/CONFIRMED → CANCELLED，逻辑删明细行释放可重结算. */
    ProfitDtos.SettlementVO cancel(Long id, ProfitDtos.CancelSettlementRequest req, Long operatorId);
}
