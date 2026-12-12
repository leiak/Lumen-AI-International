package com.lumen.reverse.service;

import com.lumen.reverse.dto.ReverseDtos;

import java.math.BigDecimal;

/** 退费与关单服务（T5）. */
public interface ReturnClosureService {
    /** 退费核销 PROCESSED→REFUNDED，金额不得超收货价值. */
    ReverseDtos.RequestView refund(Long tenantId, Long requestId, BigDecimal amount);

    /** 关单 REFUNDED/REJECTED→CLOSED. */
    ReverseDtos.RequestView close(Long tenantId, Long requestId);

    /** 在途拒签/退关→退运端口回调. */
    void onReject(Long tenantId, Long requestId, String reason);
}
