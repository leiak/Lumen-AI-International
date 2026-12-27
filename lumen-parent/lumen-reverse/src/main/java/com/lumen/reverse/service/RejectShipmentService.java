package com.lumen.reverse.service;

import com.lumen.reverse.dto.ReverseDtos;

/** 4.53 拒签自动退运编排：派送拒签事件 → 幂等建 REJECT 退货申请并推进至 EXECUTING + 联动段/转运. */
public interface RejectShipmentService {
    /**
     * 派送拒签新建事件自动触发退运。
     *
     * @param tenantId    租户
     * @param exceptionId 派送异常工单 ID（幂等键 REJECT-DLV:{exceptionId}）
     * @param customerId  派送单客户 ID
     * @param orderId     派送单关联的委托单 ID（freight_order_id）
     * @param reason      拒签描述（空白回退 "派送拒签"）
     * @return 退货申请视图（EXECUTING / 终态时按实际返回）
     */
    ReverseDtos.RequestView triggerFromDeliveryReject(Long tenantId, Long exceptionId,
                                                      Long customerId, Long orderId, String reason);
}
