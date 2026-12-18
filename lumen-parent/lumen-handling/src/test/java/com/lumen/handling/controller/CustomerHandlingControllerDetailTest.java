package com.lumen.handling.controller;

import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.customer.security.CustomerContext;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.TransshipmentService;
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

/** Iteration 4.40 — 客户侧转运任务详情端点契约. */
@ExtendWith(MockitoExtension.class)
@DisplayName("CustomerHandlingController 4.40 任务详情端点")
class CustomerHandlingControllerDetailTest {

    @Mock private TransshipmentService transshipmentService;
    @InjectMocks private CustomerHandlingController controller;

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

    private static HandlingDtos.TaskView view() {
        return new HandlingDtos.TaskView(21L, "TSK-2026-0001", 7L, 10L, 11L, 3L,
                "TRUCK", "LOADING", 5L, null, null, "req-t-1", "remark");
    }

    @Test
    @DisplayName("GET /tasks/{taskId} 委托 getOwned 且 customerId 来自 JWT")
    void task_delegatesOwned() {
        when(transshipmentService.getOwned(1L, 21L, 77L)).thenReturn(view());

        R<HandlingDtos.TaskView> res = controller.task(21L);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().taskNo()).isEqualTo("TSK-2026-0001");
        verify(transshipmentService).getOwned(1L, 21L, 77L);
    }

    @Test
    @DisplayName("注解契约：GET /tasks/{taskId} = customer:handling:view")
    void annotations_bindExpectedPathAndAuthority() throws Exception {
        Method m = CustomerHandlingController.class.getMethod("task", Long.class);
        assertThat(m.getAnnotation(GetMapping.class).value()).containsExactly("/tasks/{taskId}");
        assertThat(m.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('customer:handling:view')");
    }
}
