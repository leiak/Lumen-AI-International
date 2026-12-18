package com.lumen.segment.controller;

import com.lumen.common.api.R;
import com.lumen.customer.web.PortalIdentity;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 门户端多式联运段查询：customerId 只从 JWT 取，跨客户一律拒绝. */
@RestController
@RequestMapping("/api/customer/segments")
@RequiredArgsConstructor
public class CustomerSegmentController {
    private final SegmentService segmentService;
    private final SegmentMergeService mergeService;

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasAuthority('customer:segment:view')")
    public R<List<SegmentDtos.View>> byOrder(@PathVariable Long orderId) {
        return R.ok(segmentService.listOwned(PortalIdentity.requireTenantId(),
                orderId, PortalIdentity.requireCounterpartyId()));
    }

    /** 4.40 客户侧单条段详情：身份只从 JWT 取，归属校验在 service 层。 */
    @GetMapping("/{segmentId}")
    @PreAuthorize("hasAuthority('customer:segment:view')")
    public R<SegmentDtos.View> detail(@PathVariable Long segmentId) {
        return R.ok(segmentService.getOwned(PortalIdentity.requireTenantId(),
                segmentId, PortalIdentity.requireCounterpartyId()));
    }

    @GetMapping("/orders/{orderId}/overall")
    @PreAuthorize("hasAuthority('customer:segment:view')")
    public R<SegmentDtos.OverallView> overall(@PathVariable Long orderId) {
        Long tenantId = PortalIdentity.requireTenantId();
        Long customerId = PortalIdentity.requireCounterpartyId();
        // 先做客户归属校验（listOwned 内部校验），再派生合并状态
        segmentService.listOwned(tenantId, orderId, customerId);
        return R.ok(mergeService.merge(tenantId, orderId));
    }
}
