package com.lumen.procurement.service;

import com.lumen.procurement.dto.RfqDtos;

import java.util.List;

/** 4.52 采购询比价与多轮报价服务. */
public interface RfqService {

    RfqDtos.View create(Long tenantId, RfqDtos.CreateRequest req, Long operatorId);

    List<RfqDtos.View> list(Long tenantId, String status);

    RfqDtos.View get(Long tenantId, Long rfqId);

    List<RfqDtos.QuoteView> quotes(Long tenantId, Long rfqId, Integer roundNo, Long supplierId);

    RfqDtos.CompareView compare(Long tenantId, Long rfqId, Integer roundNo);

    RfqDtos.View open(Long tenantId, Long rfqId, Long operatorId);

    RfqDtos.QuoteView submitQuote(Long tenantId, Long rfqId, RfqDtos.SubmitQuoteRequest req, Long operatorId);

    RfqDtos.QuoteView withdrawQuote(Long tenantId, Long rfqId, Long quoteId, Long operatorId);

    RfqDtos.View closeRound(Long tenantId, Long rfqId, Long operatorId);

    RfqDtos.View nextRound(Long tenantId, Long rfqId, Long operatorId);

    RfqDtos.View award(Long tenantId, Long rfqId, RfqDtos.AwardRequest req, Long operatorId);

    RfqDtos.View cancel(Long tenantId, Long rfqId, String reason, Long operatorId);

    /** 授标后转 DRAFT 采购订单；已转过时幂等返回. */
    RfqDtos.View convertToPo(Long tenantId, Long rfqId, Long operatorId);
}
