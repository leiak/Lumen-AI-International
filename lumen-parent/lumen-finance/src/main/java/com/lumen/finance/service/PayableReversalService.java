package com.lumen.finance.service;

import com.lumen.finance.dto.PayableReversalDtos;

import java.math.BigDecimal;
import java.util.List;

/**
 * 应付冲销 / 红冲服务 (4.46)。
 *
 * <p>{@link #reverse} 整单冲销：仅 PAID → REVERSED，生成 REVERSE 流水（等额），幂等；
 * {@link #redFlush} 部分红冲：仅 PAID，生成 RED 流水，原单保持 PAID，可多次，
 * 累计（含 REVERSE）不得超过原单金额。
 */
public interface PayableReversalService {

    /** 整单冲销（按 sourcePayable + REVERSE 幂等）。 */
    PayableReversalDtos.View reverse(Long tenantId, Long payableId, String reason, Long operatorId);

    /** 部分红冲（amount > 0 且累计不超过原单金额）。 */
    PayableReversalDtos.View redFlush(Long tenantId, Long payableId, BigDecimal amount,
                                      String reason, Long operatorId);

    /** 查询冲销/红冲流水（payableId 为 null 时按租户全量）。 */
    List<PayableReversalDtos.View> list(Long tenantId, Long payableId);
}
