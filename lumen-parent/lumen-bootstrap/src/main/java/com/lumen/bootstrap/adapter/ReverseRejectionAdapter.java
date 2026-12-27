package com.lumen.bootstrap.adapter;

import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.reverse.service.ReturnRejectionPort;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 4.53 拒签退运端口真实实现：反向推动受影响委托单的段与转运任务。
 *
 * <ul>
 *   <li>SEGMENT：{@code PENDING→CANCELLED}（未开始段取消），
 *       {@code PICKED/IN_TRANSIT/ARRIVED→EXCEPTION}；其余状态跳过。</li>
 *   <li>TS：{@code PENDING/ARRIVED/LOADING→EXCEPTION}；其余跳过。</li>
 * </ul>
 *
 * <p>与 {@code LoggingReturnRejectionPort} 同 bean 类型，本类 {@link Primary} 在 bootstrap
 * 全装配时覆盖日志桩；reverse 模块单测仍走日志桩。复用既有状态机迁移，不新增转换/事件键。
 * 失败不吞，由外层事务回滚（自动链路经 dispatcher 重试，手工端点返回业务错误）。
 */
@Component
@Primary
@RequiredArgsConstructor
@Slf4j
public class ReverseRejectionAdapter implements ReturnRejectionPort {

    private static final Set<String> SEGMENT_TO_EXCEPTION = Set.of("PICKED", "IN_TRANSIT", "ARRIVED");
    private static final Set<String> TASK_TO_EXCEPTION = Set.of("PENDING", "ARRIVED", "LOADING");
    private static final String PENDING = "PENDING";
    private static final String EXCEPTION_ACTION = "exception";

    private final SegmentService segmentService;
    private final TransshipmentService transshipmentService;

    @Override
    public void triggerReturnShipment(Long tenantId, Long requestId, Long orderId, String reason) {
        if (tenantId == null || orderId == null) {
            return;
        }
        Long previous = TenantContext.get();
        try {
            TenantContext.set(tenantId);
            int segCancelled = 0;
            int segException = 0;
            int tsException = 0;
            for (SegmentDtos.View seg : segmentService.listByOrder(tenantId, orderId)) {
                if (PENDING.equals(seg.segmentStatus())) {
                    segmentService.cancel(tenantId, seg.id(), reason);
                    segCancelled++;
                } else if (SEGMENT_TO_EXCEPTION.contains(seg.segmentStatus())) {
                    segmentService.advance(tenantId, seg.id(),
                            new SegmentDtos.AdvanceRequest(EXCEPTION_ACTION, reason, null));
                    segException++;
                }
            }
            for (HandlingDtos.TaskView task : transshipmentService.listByOrder(tenantId, orderId)) {
                if (TASK_TO_EXCEPTION.contains(task.tsStatus())) {
                    transshipmentService.advance(tenantId, task.id(),
                            new HandlingDtos.AdvanceRequest(EXCEPTION_ACTION, reason, null));
                    tsException++;
                }
            }
            log.info("[reverse.reject] tenant={} request={} order={} segCancelled={} segException={} tsException={}",
                    tenantId, requestId, orderId, segCancelled, segException, tsException);
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }
}
