package com.lumen.reverse.listener;

import com.lumen.common.tenant.TenantContext;
import com.lumen.dispatch.entity.WmsDeliveryOrder;
import com.lumen.dispatch.event.DeliveryExceptionStateChangedEvent;
import com.lumen.dispatch.mapper.WmsDeliveryOrderMapper;
import com.lumen.reverse.service.RejectShipmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 4.53 派送拒签事件监听器：`delivery_exception.state_changed` 且 `type=REJECTED` 的新建迁移
 * (`fromState == null && toState == OPEN`) 触发逆向自动退运。
 *
 * <p>只处理新建事件：reopen（CLOSED→OPEN）与后续流转不触发，避免重复退运。
 * 派送单不存在 / 未关联委托单 / 无客户 → 记日志跳过，不阻断派送链路；业务异常抛回
 * outbox dispatcher 走重试/死信。幂等由 request_id 与状态续跑兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReverseDeliveryRejectListener {

    private static final String TYPE_REJECTED = "REJECTED";

    private final WmsDeliveryOrderMapper deliveryOrderMapper;
    private final RejectShipmentService rejectShipmentService;

    @EventListener
    public void onDeliveryExceptionStateChanged(DeliveryExceptionStateChangedEvent e) {
        if (e == null || !TYPE_REJECTED.equals(e.getType())
                || e.getFromState() != null || !"OPEN".equals(e.getToState())) {
            return;
        }
        Long previous = TenantContext.get();
        try {
            TenantContext.set(e.getTenantId());
            WmsDeliveryOrder delivery = deliveryOrderMapper.selectById(e.getOrderId());
            if (delivery == null) {
                log.warn("[reject-linkage] 派送单不存在，跳过 tenant={} deliveryOrderId={} exceptionId={}",
                        e.getTenantId(), e.getOrderId(), e.getExceptionId());
                return;
            }
            if (delivery.getFreightOrderId() == null || delivery.getCustomerId() == null) {
                log.warn("[reject-linkage] 派送单未关联委托单/客户，跳过 tenant={} deliveryOrderId={} "
                                + "freightOrderId={} customerId={} exceptionId={}",
                        e.getTenantId(), delivery.getId(), delivery.getFreightOrderId(),
                        delivery.getCustomerId(), e.getExceptionId());
                return;
            }
            rejectShipmentService.triggerFromDeliveryReject(
                    e.getTenantId(), e.getExceptionId(), delivery.getCustomerId(),
                    delivery.getFreightOrderId(), e.getDescription());
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }
}
