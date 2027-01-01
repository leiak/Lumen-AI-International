package com.lumen.quotation.service;

import com.lumen.quotation.dto.QuotationDtos;

import java.util.List;

/** 报价单服务. */
public interface QuotationService {

    /** 4.62 试算（不落库）：币种/折扣/覆盖价目行 → 契约化结果. */
    QuotationDtos.ComputeView compute(Long tenantId, QuotationDtos.ComputeRequest request);

    /** 4.62 草稿/已驳回报价：整表替换费用行 + 折扣，重算金额/成本/毛利. */
    QuotationDtos.View updateItems(Long tenantId, Long quotationId, QuotationDtos.UpdateItemsRequest request);

    QuotationDtos.View createDraft(Long tenantId, Long salesId, QuotationDtos.CreateDraftRequest request);

    QuotationDtos.View submit(Long tenantId, Long quotationId);

    QuotationDtos.View approve(Long tenantId, Long quotationId, Long approverId, String role);

    QuotationDtos.View rejectBySupervisor(Long tenantId, Long quotationId, Long approverId,
                                          String role, QuotationDtos.RejectRequest request);

    /** 唯一锁价时点：锁汇率、锁有效期、发事件. */
    QuotationDtos.View send(Long tenantId, Long quotationId);

    QuotationDtos.View withdraw(Long tenantId, Long quotationId);

    QuotationDtos.View get(Long tenantId, Long quotationId);

    /** 门户详情：强制客户归属校验. */
    QuotationDtos.View getOwned(Long tenantId, Long quotationId, Long customerId);

    /** 门户详情（4.60）：归属校验 + 仅客户可见状态；内部态（DRAFT 等）按不存在（404）处理. */
    QuotationDtos.View getVisibleOwned(Long tenantId, Long quotationId, Long customerId);

    List<QuotationDtos.View> list(Long tenantId, String status, Long customerId);

    /**
     * 门户列表（4.60）：仅返回客户可见状态（SENT/VIEWED/ACCEPTED/REJECTED/EXPIRED），
     * customerId 强制取自门户身份；status 非可见状态或空白时按可见集合过滤。
     */
    List<QuotationDtos.View> listForCustomer(Long tenantId, Long customerId, String status);

    QuotationDtos.View markViewed(Long tenantId, Long quotationId, Long customerId);

    QuotationDtos.View accept(Long tenantId, Long quotationId, Long customerId);

    QuotationDtos.View rejectByCustomer(Long tenantId, Long quotationId, Long customerId, String reason);

    /** SLA 扫描/过期采纳使用. */
    void expire(Long tenantId, Long quotationId);

    /** 转委托 listener 回填幂等键. */
    void markConverted(Long tenantId, Long quotationId, Long orderId);

    /** 汇率变动时重算未锁定报价（已发送报价不动），返回重算条数. */
    int recalculateByCurrency(String fromCurrency, String toCurrency);
}
