package com.lumen.segment.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.customer.security.CustomerContext;
import com.lumen.segment.dto.SegmentDtos;
import com.lumen.segment.service.SegmentMergeService;
import com.lumen.segment.service.SegmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Iteration 4.40 — 客户侧段详情端点契约（身份只从 JWT 上下文取 + 权限码/路径锁定）. */
@ExtendWith(MockitoExtension.class)
@DisplayName("CustomerSegmentController 4.40 段详情端点")
class CustomerSegmentControllerDetailTest {

    @Mock private SegmentService segmentService;
    @Mock private SegmentMergeService mergeService;
    @InjectMocks private CustomerSegmentController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        CustomerContext.set(9L, 77L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        CustomerContext.clear();
    }

    private static SegmentDtos.View view() {
        return new SegmentDtos.View(11L, "SEG-2026-0001", 7L, 1, "SEA", 101L, 102L,
                9L, null, null, "PICKED", null, "req-1", "remark");
    }

    @Test
    @DisplayName("GET /{segmentId} 委托 getOwned 且 customerId 来自 JWT")
    void detail_delegatesOwned() {
        when(segmentService.getOwned(1L, 11L, 77L)).thenReturn(view());

        R<SegmentDtos.View> res = controller.detail(11L);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().segmentNoLabel()).isEqualTo("SEG-2026-0001");
        verify(segmentService).getOwned(1L, 11L, 77L);
    }

    @Test
    @DisplayName("注解契约：GET /{segmentId} = customer:segment:view")
    void annotations_bindExpectedPathAndAuthority() throws Exception {
        Method m = CustomerSegmentController.class.getMethod("detail", Long.class);
        assertThat(m.getAnnotation(GetMapping.class).value()).containsExactly("/{segmentId}");
        assertThat(m.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('customer:segment:view')");
    }
}
