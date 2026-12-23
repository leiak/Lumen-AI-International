package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.QualityClaimDtos;
import com.lumen.procurement.service.QualityClaimService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.50 质量扣款控制器单测：端点委托 + 权限/审计注解. */
@ExtendWith(MockitoExtension.class)
class QualityClaimControllerTest {

    private static final long TENANT = 1L;
    private static final long ID = 88L;
    private static final long OPERATOR = 42L;

    @Mock QualityClaimService service;
    @InjectMocks QualityClaimController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(TENANT);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(String.valueOf(OPERATOR), null, List.of()));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("list / get 委托 service")
    void reads_delegate() {
        when(service.list(TENANT, null, null)).thenReturn(List.of());
        when(service.get(TENANT, ID)).thenReturn(view("DRAFT"));
        assertThat(controller.list(null, null).getData()).isEmpty();
        assertThat(controller.get(ID).getData().id()).isEqualTo(ID);
    }

    @Test
    @DisplayName("create 委托 service（含 penaltyRate 与当前操作人）")
    void create_delegates() {
        when(service.create(eq(TENANT), eq(100L), eq("SKU-1"), any(BigDecimal.class), eq("破损"), eq(OPERATOR)))
                .thenReturn(view("DRAFT"));
        R<QualityClaimDtos.View> res = controller.create(
                new QualityClaimDtos.CreateRequest(100L, "SKU-1", new BigDecimal("0.8"), "破损"));
        assertThat(res.getData().id()).isEqualTo(ID);
    }

    @Test
    @DisplayName("submit / approve / reject / settle 委托 service")
    void writes_delegate() {
        when(service.submit(TENANT, ID, OPERATOR)).thenReturn(view("SUBMITTED"));
        when(service.approve(TENANT, ID, OPERATOR)).thenReturn(view("APPROVED"));
        when(service.reject(TENANT, ID, "证据不足", OPERATOR)).thenReturn(view("REJECTED"));
        when(service.settle(TENANT, ID, OPERATOR)).thenReturn(view("SETTLED"));

        assertThat(controller.submit(ID).getData().status()).isEqualTo("SUBMITTED");
        assertThat(controller.approve(ID).getData().status()).isEqualTo("APPROVED");
        assertThat(controller.reject(ID, new QualityClaimDtos.RejectRequest("证据不足"))
                .getData().status()).isEqualTo("REJECTED");
        assertThat(controller.settle(ID).getData().status()).isEqualTo("SETTLED");
        verify(service).submit(TENANT, ID, OPERATOR);
    }

    @Test
    @DisplayName("读端点权限 purchase:quality_claim:view；写端点 purchase:quality_claim:manage + @Audit")
    void annotations() throws Exception {
        assertPerm("list", "hasAuthority('purchase:quality_claim:view')", String.class, Long.class);
        assertPerm("get", "hasAuthority('purchase:quality_claim:view')", Long.class);
        assertPerm("create", "hasAuthority('purchase:quality_claim:manage')",
                QualityClaimDtos.CreateRequest.class);
        assertPerm("submit", "hasAuthority('purchase:quality_claim:manage')", Long.class);
        assertPerm("approve", "hasAuthority('purchase:quality_claim:manage')", Long.class);
        assertPerm("reject", "hasAuthority('purchase:quality_claim:manage')",
                Long.class, QualityClaimDtos.RejectRequest.class);
        assertPerm("settle", "hasAuthority('purchase:quality_claim:manage')", Long.class);
    }

    private void assertPerm(String name, String expected, Class<?>... argTypes) throws Exception {
        Method m = QualityClaimController.class.getMethod(name, argTypes);
        PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
        assertThat(ann).as(name + " 的 @PreAuthorize").isNotNull();
        assertThat(ann.value()).isEqualTo(expected);
        Audit audit = m.getAnnotation(Audit.class);
        if (!name.equals("list") && !name.equals("get")) {
            assertThat(audit).as(name + " 的 @Audit").isNotNull();
        }
    }

    private static QualityClaimDtos.View view(String status) {
        return new QualityClaimDtos.View(ID, "QCL-1", 100L, 7L, 500L, "SKU-1", "配件A",
                "UNQUALIFIED", new BigDecimal("3"), new BigDecimal("10"), new BigDecimal("0.8"),
                new BigDecimal("24.0000"), "CNY", "破损", status, null, null, null, null, null);
    }
}
