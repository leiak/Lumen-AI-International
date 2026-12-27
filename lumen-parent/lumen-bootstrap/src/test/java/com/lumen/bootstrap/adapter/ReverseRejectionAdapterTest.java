package com.lumen.bootstrap.adapter;

import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.53 拒签端口真实适配器单测：只推动允许迁出的段/转运状态. */
@ExtendWith(MockitoExtension.class)
class ReverseRejectionAdapterTest {

    @Mock private SegmentService segmentService;
    @Mock private TransshipmentService transshipmentService;

    private ReverseRejectionAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new ReverseRejectionAdapter(segmentService, transshipmentService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("段 PENDING→CANCELLED、PICKED/IN_TRANSIT/ARRIVED→EXCEPTION；终态跳过")
    void segmentStateFiltering() {
        when(segmentService.listByOrder(1L, 900L)).thenReturn(List.of(
                seg(1L, "PENDING"), seg(2L, "PICKED"), seg(3L, "IN_TRANSIT"),
                seg(4L, "ARRIVED"), seg(5L, "DELIVERED"), seg(6L, "EXCEPTION"), seg(7L, "CANCELLED")));
        when(transshipmentService.listByOrder(1L, 900L)).thenReturn(List.of());

        adapter.triggerReturnShipment(1L, 5L, 900L, "客户拒签");

        verify(segmentService).cancel(1L, 1L, "客户拒签");
        for (long id : new long[]{2L, 3L, 4L}) {
            verify(segmentService).advance(1L, id, new SegmentDtos.AdvanceRequest("exception", "客户拒签", null));
        }
        for (long id : new long[]{5L, 6L, 7L}) {
            verify(segmentService, never()).advance(eq(1L), eq(id), any());
            verify(segmentService, never()).cancel(eq(1L), eq(id), anyString());
        }
    }

    @Test
    @DisplayName("转运 PENDING/ARRIVED/LOADING→EXCEPTION；TRANSFERRED/DEPARTED/EXCEPTION 跳过")
    void taskStateFiltering() {
        when(segmentService.listByOrder(1L, 900L)).thenReturn(List.of());
        when(transshipmentService.listByOrder(1L, 900L)).thenReturn(List.of(
                task(11L, "PENDING"), task(12L, "ARRIVED"), task(13L, "LOADING"),
                task(14L, "TRANSFERRED"), task(15L, "DEPARTED"), task(16L, "EXCEPTION")));

        adapter.triggerReturnShipment(1L, 5L, 900L, "客户拒签");

        for (long id : new long[]{11L, 12L, 13L}) {
            verify(transshipmentService).advance(1L, id,
                    new HandlingDtos.AdvanceRequest("exception", "客户拒签", null));
        }
        for (long id : new long[]{14L, 15L, 16L}) {
            verify(transshipmentService, never()).advance(eq(1L), eq(id), any());
        }
    }

    @Test
    @DisplayName("orderId 为空不触达段/转运服务")
    void nullOrderIdNoop() {
        adapter.triggerReturnShipment(1L, 5L, null, "拒签");

        verifyNoInteractions(segmentService, transshipmentService);
    }

    @Test
    @DisplayName("调用期间设置租户上下文并在结束后恢复")
    void tenantContextRestored() {
        TenantContext.set(7L);
        when(segmentService.listByOrder(anyLong(), anyLong())).thenAnswer(inv -> {
            assertThat(TenantContext.get()).isEqualTo(1L);
            return List.of();
        });
        when(transshipmentService.listByOrder(anyLong(), anyLong())).thenAnswer(inv -> {
            assertThat(TenantContext.get()).isEqualTo(1L);
            return List.of();
        });

        adapter.triggerReturnShipment(1L, 5L, 900L, "拒签");

        assertThat(TenantContext.get()).isEqualTo(7L);
    }

    private static SegmentDtos.View seg(Long id, String status) {
        return new SegmentDtos.View(id, "SEG-" + id, 900L, 1, "SEA", 1L, 2L, 3L,
                null, null, status, null, "REQ-" + id, null);
    }

    private static HandlingDtos.TaskView task(Long id, String status) {
        return new HandlingDtos.TaskView(id, "TSK-" + id, 900L, 1L, 2L, 3L, "DIRECT",
                status, null, null, null, "REQ-T" + id, null);
    }
}
