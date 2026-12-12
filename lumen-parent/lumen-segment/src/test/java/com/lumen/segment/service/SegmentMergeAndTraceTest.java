package com.lumen.segment.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.entity.OrderSegment;
import com.lumen.segment.entity.SegmentHandover;
import com.lumen.segment.mapper.OrderSegmentMapper;
import com.lumen.segment.mapper.SegmentHandoverMapper;
import com.lumen.segment.service.impl.ResponsibilityTraceServiceImpl;
import com.lumen.segment.service.impl.SegmentMergeServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SegmentMergeAndTraceTest {

    @Mock private SegmentService segmentService;
    @Mock private SegmentHandoverMapper handoverMapper;
    @Mock private OrderSegmentMapper segmentMapper;

    private SegmentMergeService mergeService;
    private ResponsibilityTraceService traceService;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{OrderSegment.class, SegmentHandover.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        mergeService = new SegmentMergeServiceImpl(segmentService);
        traceService = new ResponsibilityTraceServiceImpl(handoverMapper, segmentMapper);
    }

    @Test
    @DisplayName("全段交付 → ALL_DELIVERED")
    void allDelivered() {
        when(segmentService.listByOrder(1L, 7L)).thenReturn(List.of(
                view("DELIVERED"), view("DELIVERED")));
        assertThat(mergeService.merge(1L, 7L).overallStatus()).isEqualTo("ALL_DELIVERED");
    }

    @Test
    @DisplayName("任一异常 → EXCEPTION")
    void anyException() {
        when(segmentService.listByOrder(1L, 7L)).thenReturn(List.of(
                view("DELIVERED"), view("EXCEPTION")));
        assertThat(mergeService.merge(1L, 7L).overallStatus()).isEqualTo("EXCEPTION");
    }

    @Test
    @DisplayName("有段在途 → IN_TRANSIT")
    void inTransit() {
        when(segmentService.listByOrder(1L, 7L)).thenReturn(List.of(
                view("DELIVERED"), view("IN_TRANSIT")));
        assertThat(mergeService.merge(1L, 7L).overallStatus()).isEqualTo("IN_TRANSIT");
    }

    @Test
    @DisplayName("空段/全取消 → PENDING")
    void pending() {
        when(segmentService.listByOrder(1L, 7L)).thenReturn(List.of());
        assertThat(mergeService.merge(1L, 7L).overallStatus()).isEqualTo("PENDING");
        when(segmentService.listByOrder(1L, 8L)).thenReturn(List.of(view("CANCELLED")));
        assertThat(mergeService.merge(1L, 8L).overallStatus()).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("合并视图统计条数")
    void counts() {
        when(segmentService.listByOrder(1L, 7L)).thenReturn(List.of(
                view("DELIVERED"), view("EXCEPTION"), view("IN_TRANSIT")));
        SegmentDtos.OverallView v = mergeService.merge(1L, 7L);
        assertThat(v.totalSegments()).isEqualTo(3);
        assertThat(v.deliveredSegments()).isEqualTo(1);
        assertThat(v.exceptionSegments()).isEqualTo(1);
    }

    @Test
    @DisplayName("责任链回溯：前段承运人→交接责任方→后段承运人")
    void traceChain() {
        SegmentHandover h = new SegmentHandover();
        h.setId(5L);
        h.setTenantId(1L);
        h.setOrderId(7L);
        h.setFromSegmentId(10L);
        h.setToSegmentId(11L);
        h.setResponsibilityParty("CARRIER_A");
        when(handoverMapper.selectOne(any())).thenReturn(h);
        when(segmentMapper.selectOne(any())).thenReturn(seg(100L), seg(200L));

        SegmentDtos.TraceView v = traceService.trace(1L, 5L);

        assertThat(v.responsibilityParty()).isEqualTo("CARRIER_A");
        assertThat(v.chain()).containsExactly("FROM_SEGMENT:100", "HANDOVER:CARRIER_A", "TO_SEGMENT:200");
    }

    private static SegmentDtos.View view(String status) {
        return new SegmentDtos.View(1L, "SEG-1", 7L, 1, "SEA", null, null, null,
                null, null, status, null, null, null);
    }

    private static OrderSegment seg(Long carrierId) {
        OrderSegment s = new OrderSegment();
        s.setCarrierId(carrierId);
        return s;
    }
}
