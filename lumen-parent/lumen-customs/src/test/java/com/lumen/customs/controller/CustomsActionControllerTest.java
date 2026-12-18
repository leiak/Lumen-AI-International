package com.lumen.customs.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.service.CustomsDeclarationService;
import com.lumen.customs.service.CustomsExportService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 4.41-T1 — 报关两个补口动作端点契约：直接调用委托给 service，反射锁路径 / 权限码 / @Audit。
 *
 * <p>单元测试不启 Spring，权限与审计注解只能用反射锁（与 4.39 order-ref 契约测试同范式）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CustomsController 4.41 redraft / inspect-exception 端点")
class CustomsActionControllerTest {

    @Mock private CustomsDeclarationService service;
    @Mock private CustomsExportService exportService;

    private CustomsController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new CustomsController(service, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("POST /{id}/redraft 委托 redraft(tenant, id, reason)")
    void redraft_delegates() {
        when(service.redraft(1L, 7L, "补充资料")).thenReturn(view("DRAFT"));

        R<CustomsDtos.View> res = controller.redraft(7L, Map.of("reason", "补充资料"));

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().declarationStatus()).isEqualTo("DRAFT");
        verify(service).redraft(1L, 7L, "补充资料");
    }

    @Test
    @DisplayName("POST /{id}/redraft 允许无请求体（reason=null）")
    void redraft_nullBody() {
        when(service.redraft(1L, 7L, null)).thenReturn(view("DRAFT"));

        R<CustomsDtos.View> res = controller.redraft(7L, null);

        assertThat(res.getCode()).isZero();
        verify(service).redraft(1L, 7L, null);
    }

    @Test
    @DisplayName("POST /{id}/inspect-exception 委托 inspectException(tenant, id, reason)")
    void inspectException_delegates() {
        when(service.inspectException(1L, 7L, "箱体破损")).thenReturn(view("INSPECTION_EXCEPTION"));

        R<CustomsDtos.View> res = controller.inspectException(7L, Map.of("reason", "箱体破损"));

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().declarationStatus()).isEqualTo("INSPECTION_EXCEPTION");
        verify(service).inspectException(1L, 7L, "箱体破损");
    }

    @Test
    @DisplayName("注解契约：redraft=customs:create / inspect-exception=customs:inspect，均带 @Audit")
    void annotations_bindExpectedPathsAuthoritiesAndAudit() throws Exception {
        Method redraft = CustomsController.class.getMethod("redraft", Long.class, Map.class);
        assertThat(redraft.getAnnotation(PostMapping.class).value()).containsExactly("/{id}/redraft");
        assertThat(redraft.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('customs:create')");
        Audit redraftAudit = redraft.getAnnotation(Audit.class);
        assertThat(redraftAudit).isNotNull();
        assertThat(redraftAudit.action()).isEqualTo("redraft");
        assertThat(redraftAudit.resource()).isEqualTo("customs_declaration");

        Method inspectException = CustomsController.class.getMethod(
                "inspectException", Long.class, Map.class);
        assertThat(inspectException.getAnnotation(PostMapping.class).value())
                .containsExactly("/{id}/inspect-exception");
        assertThat(inspectException.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('customs:inspect')");
        Audit exceptionAudit = inspectException.getAnnotation(Audit.class);
        assertThat(exceptionAudit).isNotNull();
        assertThat(exceptionAudit.action()).isEqualTo("inspect_exception");
        assertThat(exceptionAudit.resource()).isEqualTo("customs_declaration");
    }

    private static CustomsDtos.View view(String status) {
        return new CustomsDtos.View(7L, "DEC-20261218-000001", null, 11L, "EXPORT", status,
                null, null, "MISSING", "REQ-1", null, null, null, List.of());
    }
}
