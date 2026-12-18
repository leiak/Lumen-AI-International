package com.lumen.handling.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.service.DirectLoadPolicy;
import com.lumen.handling.service.HandlingOrderService;
import com.lumen.handling.service.HandlingResourceService;
import com.lumen.handling.service.HandlingTaskExportService;
import com.lumen.handling.service.TransitHubService;
import com.lumen.handling.service.TransshipmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 4.42-T1 — 枢纽/资源 CRUD 端点契约：反射锁路径 / 权限码 / @Audit，直接调用锁委托。
 *
 * <p>单元测试不启 Spring，注解只能用反射锁（与 4.39/4.41 契约测试同范式）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HandlingController 4.42 枢纽/资源 CRUD 端点")
class HandlingCrudControllerTest {

    @Mock private TransshipmentService transshipmentService;
    @Mock private HandlingOrderService orderService;
    @Mock private HandlingResourceService resourceService;
    @Mock private TransitHubService hubService;
    @Mock private DirectLoadPolicy directLoadPolicy;
    @Mock private HandlingTaskExportService exportService;

    private HandlingController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new HandlingController(transshipmentService, orderService, resourceService,
                hubService, directLoadPolicy, exportService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("createHub 委托 hubService.create(tenant, body)")
    void createHub_delegates() {
        HandlingDtos.HubUpsertRequest body = new HandlingDtos.HubUpsertRequest(
                "HUB-NEW", "新枢纽", "YARD", "CN", null, null, new BigDecimal("10"), null);
        when(hubService.create(1L, body)).thenReturn(hubView());

        R<HandlingDtos.HubView> res = controller.createHub(body);

        assertThat(res.getCode()).isZero();
        assertThat(res.getData().hubNo()).isEqualTo("HUB-NEW");
        verify(hubService).create(1L, body);
    }

    @Test
    @DisplayName("listResources 委托 resourceService.list(tenant, hubId, status)")
    void listResources_delegates() {
        when(resourceService.list(1L, 21L, "OCCUPIED")).thenReturn(List.of(resourceView()));

        R<List<HandlingDtos.ResourceView>> res = controller.listResources(21L, "OCCUPIED");

        assertThat(res.getCode()).isZero();
        assertThat(res.getData()).hasSize(1);
        verify(resourceService).list(1L, 21L, "OCCUPIED");
    }

    @Test
    @DisplayName("createResource / deleteHub 委托对应服务方法")
    void writeEndpoints_delegate() {
        HandlingDtos.ResourceUpsertRequest body = new HandlingDtos.ResourceUpsertRequest(
                "RES-NEW", "DOCK", null, 21L, null);
        when(resourceService.create(1L, body)).thenReturn(resourceView());

        assertThat(controller.createResource(body).getData().resourceNo()).isEqualTo("RES-0005");
        verify(resourceService).create(1L, body);

        controller.deleteHub(21L);
        verify(hubService).delete(1L, 21L);
    }

    @Test
    @DisplayName("读端点：hubs/{id} 与 resources/{id} 均为 handling:view")
    void readEndpoints_annotations() throws Exception {
        Method getHub = HandlingController.class.getMethod("getHub", Long.class);
        assertThat(getHub.getAnnotation(GetMapping.class).value()).containsExactly("/hubs/{id}");
        assertThat(getHub.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('handling:view')");

        Method getResource = HandlingController.class.getMethod("getResource", Long.class);
        assertThat(getResource.getAnnotation(GetMapping.class).value()).containsExactly("/resources/{id}");
        assertThat(getResource.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('handling:view')");

        Method listResources = HandlingController.class.getMethod("listResources", Long.class, String.class);
        assertThat(listResources.getAnnotation(GetMapping.class).value()).containsExactly("/resources");
        assertThat(listResources.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('handling:view')");
    }

    @Test
    @DisplayName("枢纽写端点：handling:hub:manage + @Audit(create/update/delete)")
    void hubWriteEndpoints_annotations() throws Exception {
        assertWrite("createHub", HandlingDtos.HubUpsertRequest.class, null, "/hubs", PostMapping.class,
                "create", "handling_hub");
        assertWrite("updateHub", Long.class, HandlingDtos.HubUpsertRequest.class, "/hubs/{id}",
                PutMapping.class, "update", "handling_hub");
        assertWrite("deleteHub", Long.class, null, "/hubs/{id}", DeleteMapping.class,
                "delete", "handling_hub");
    }

    @Test
    @DisplayName("资源写端点：handling:resource:manage + @Audit(create/update/delete)")
    void resourceWriteEndpoints_annotations() throws Exception {
        assertWrite("createResource", HandlingDtos.ResourceUpsertRequest.class, null, "/resources", PostMapping.class,
                "create", "handling_resource");
        assertWrite("updateResource", Long.class, HandlingDtos.ResourceUpsertRequest.class, "/resources/{id}",
                PutMapping.class, "update", "handling_resource");
        assertWrite("deleteResource", Long.class, null, "/resources/{id}", DeleteMapping.class,
                "delete", "handling_resource");
    }

    private static void assertWrite(String name, Class<?> arg1, Class<?> arg2, String path,
                                    Class<? extends java.lang.annotation.Annotation> mapping,
                                    String action, String resource) throws Exception {
        Method m = arg2 == null
                ? HandlingController.class.getMethod(name, arg1)
                : HandlingController.class.getMethod(name, arg1, arg2);
        java.lang.annotation.Annotation ann = m.getAnnotation(mapping);
        assertThat(ann).as("%s 应有 %s", name, mapping.getSimpleName()).isNotNull();
        String[] value = (String[]) mapping.getMethod("value").invoke(ann);
        assertThat(value).containsExactly(path);
        assertThat(m.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('" + (path.startsWith("/hubs") ? "handling:hub:manage" : "handling:resource:manage") + "')");
        Audit audit = m.getAnnotation(Audit.class);
        assertThat(audit).as("%s 应有 @Audit", name).isNotNull();
        assertThat(audit.action()).isEqualTo(action);
        assertThat(audit.resource()).isEqualTo(resource);
    }

    private static HandlingDtos.HubView hubView() {
        return new HandlingDtos.HubView(88L, "HUB-NEW", "新枢纽", "YARD", "CN", null, null,
                new BigDecimal("10"), "NORMAL");
    }

    private static HandlingDtos.ResourceView resourceView() {
        return new HandlingDtos.ResourceView(99L, "RES-0005", "DOCK", null, 21L, "IDLE", null, null);
    }
}
