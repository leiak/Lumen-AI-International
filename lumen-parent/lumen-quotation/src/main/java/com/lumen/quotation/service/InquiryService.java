package com.lumen.quotation.service;

import com.lumen.quotation.dto.InquiryDtos;

import java.util.List;

/** 询价单服务. */
public interface InquiryService {

    /** 创建询价: 生成 INQ 单号 + 写货物 + 起算 SLA, 初态 PENDING_ASSIGN. */
    InquiryDtos.View create(Long tenantId, InquiryDtos.CreateRequest request);

    InquiryDtos.View get(Long tenantId, Long inquiryId);

    /** 门户详情：强制客户归属校验（4.60）. 归属不符抛 FORBIDDEN(24007). */
    InquiryDtos.View getOwned(Long tenantId, Long inquiryId, Long customerId);

    List<InquiryDtos.View> list(Long tenantId, String status, Long customerId);

    /** 分配销售 → ASSIGNED, 并写 sla_due_at. */
    void assign(Long tenantId, Long inquiryId, Long salesId);

    /** 销售接受 → QUOTING. */
    void accept(Long tenantId, Long inquiryId);

    /** 转派 → PENDING_ASSIGN；只有主管可转派。 */
    void forward(Long tenantId, Long inquiryId, String actorRole);

    /** 撤回 → WITHDRAWN. */
    void withdraw(Long tenantId, Long inquiryId);

    /** 报价发送后把询价推进到 QUOTED. */
    void markQuoted(Long tenantId, Long inquiryId, Long quotationId);

    /** 客户采纳报价 → ACCEPTED. */
    void acceptQuotation(Long tenantId, Long inquiryId, Long quotationId);

    /** 客户拒绝 → REJECTED. */
    void reject(Long tenantId, Long inquiryId);

    /** SLA 扫描超时 → EXPIRED. */
    void expire(Long tenantId, Long inquiryId);
}
