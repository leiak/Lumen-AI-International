package com.lumen.segment.service.impl;

import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 主状态合并实现：只读，不改任何上游单据. */
@Service
@RequiredArgsConstructor
public class SegmentMergeServiceImpl implements SegmentMergeService {
    private static final String DELIVERED = "DELIVERED";
    private static final String EXCEPTION = "EXCEPTION";
    private static final String CANCELLED = "CANCELLED";

    private final SegmentService segmentService;

    @Override
    public SegmentDtos.OverallView merge(Long tenantId, Long orderId) {
        List<SegmentDtos.View> segments = segmentService.listByOrder(tenantId, orderId);
        if (segments.isEmpty()) {
            return new SegmentDtos.OverallView(orderId, "PENDING", 0, 0, 0, segments);
        }
        long delivered = segments.stream().filter(s -> DELIVERED.equals(s.segmentStatus())).count();
        long exceptions = segments.stream().filter(s -> EXCEPTION.equals(s.segmentStatus())).count();
        long active = segments.stream()
                .filter(s -> !DELIVERED.equals(s.segmentStatus())
                        && !EXCEPTION.equals(s.segmentStatus())
                        && !CANCELLED.equals(s.segmentStatus()))
                .count();

        String overall;
        if (exceptions > 0) overall = "EXCEPTION";
        else if (delivered == segments.size()) overall = "ALL_DELIVERED";
        else if (active > 0) overall = "IN_TRANSIT";
        else overall = "PENDING";

        return new SegmentDtos.OverallView(orderId, overall, segments.size(),
                (int) delivered, (int) exceptions, segments);
    }
}
