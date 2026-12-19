package com.lumen.finance.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.finance.dto.PayableDtos;
import com.lumen.finance.dto.PayableReversalDtos;
import com.lumen.finance.service.PayableService;
import com.lumen.finance.service.PayableReversalService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.43 — 供应商应付控制器契约：反射锁路径 / 权限 / @Audit，直接调用锁委托。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PayableController 4.43 供应商应付端点")
class PayableControllerTest {

    @Mock private PayableService payableService;
    @Mock private PayableReversalService payableReversalService;

    private PayableController controller;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
        controller = new PayableController(payableService, payableReversalService);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("类级路径 /api/v1/finance/payables")
    void classMapping() throws Exception {
        RequestMapping rm = PayableController.class.getAnnotation(RequestMapping.class);
        assertThat(rm).isNotNull();
        assertThat(rm.value()).containsExactly("/api/v1/finance/payables");
        assertThat(PayableController.class.getMethod("list", String.class, Long.class)).isNotNull();
    }

    @Test
    @DisplayName("list / get：finance:payable:view + 委托")
    void listAndGet_delegate() {
        PayableDtos.View view = view();
        when(payableService.list(1L, "OPEN", 9L)).thenReturn(List.of(view));
        when(payableService.get(1L, 5L)).thenReturn(view);

        R<List<PayableDtos.View>> listRes = controller.list("OPEN", 9L);
        R<PayableDtos.View> getRes = controller.get(5L);

        assertThat(listRes.getCode()).isZero();
        assertThat(listRes.getData()).hasSize(1);
        assertThat(getRes.getData().payableNo()).isEqualTo("AP-001");
        verify(payableService).list(1L, "OPEN", 9L);
        verify(payableService).get(1L, 5L);
    }

    @Test
    @DisplayName("approve / pay / cancel：委托并透传 reason")
    void writeActions_delegate() {
        when(payableService.approve(1L, 5L, null)).thenReturn(view());
        when(payableService.pay(1L, 5L, null)).thenReturn(view());
        when(payableService.cancel(1L, 5L, "重复下单", null)).thenReturn(view());

        assertThat(controller.approve(5L).getCode()).isZero();
        assertThat(controller.pay(5L).getCode()).isZero();
        assertThat(controller.cancel(5L, Map.of("reason", "重复下单")).getCode()).isZero();

        verify(payableService).approve(1L, 5L, null);
        verify(payableService).pay(1L, 5L, null);
        verify(payableService).cancel(1L, 5L, "重复下单", null);
    }

    @Test
    @DisplayName("4.46 reversals / reverse / red-flush：委托并透传参数")
    void reversalActions_delegate() {
        PayableReversalDtos.View rv = new PayableReversalDtos.View(9L, "PRV-001", 5L, "REVERSE",
                BigDecimal.TEN, "CNY", "重复付款", 7L, LocalDateTime.now());
        when(payableReversalService.list(1L, 5L)).thenReturn(List.of(rv));
        when(payableReversalService.reverse(1L, 5L, "重复付款", null)).thenReturn(rv);
        when(payableReversalService.redFlush(1L, 5L, new BigDecimal("30"), "短款", null)).thenReturn(rv);

        assertThat(controller.reversals(5L).getData()).hasSize(1);
        assertThat(controller.reverse(5L, Map.of("reason", "重复付款")).getCode()).isZero();
        assertThat(controller.redFlush(5L, Map.of("amount", "30", "reason", "短款")).getCode()).isZero();

        verify(payableReversalService).list(1L, 5L);
        verify(payableReversalService).reverse(1L, 5L, "重复付款", null);
        verify(payableReversalService).redFlush(1L, 5L, new BigDecimal("30"), "短款", null);
    }

    @Test
    @DisplayName("4.46 端点权限：reversals=view / reverse=reverse / red-flush=redflush")
    void reversalEndpoints_annotations() throws Exception {
        Method reversals = PayableController.class.getMethod("reversals", Long.class);
        assertThat(reversals.getAnnotation(GetMapping.class).value()).containsExactly("/{id}/reversals");
        assertThat(reversals.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:view')");

        Method reverse = PayableController.class.getMethod("reverse", Long.class, Map.class);
        assertThat(reverse.getAnnotation(PostMapping.class).value()).containsExactly("/{id}/reverse");
        assertThat(reverse.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:reverse')");
        assertThat(reverse.getAnnotation(Audit.class).action()).isEqualTo("reverse");

        Method redFlush = PayableController.class.getMethod("redFlush", Long.class, Map.class);
        assertThat(redFlush.getAnnotation(PostMapping.class).value()).containsExactly("/{id}/red-flush");
        assertThat(redFlush.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:redflush')");
        assertThat(redFlush.getAnnotation(Audit.class).action()).isEqualTo("red_flush");
    }

    @Test
    @DisplayName("读端点权限：finance:payable:view；路径 / 与 /{id}")
    void readEndpoints_annotations() throws Exception {
        Method list = PayableController.class.getMethod("list", String.class, Long.class);
        assertThat(list.getAnnotation(GetMapping.class)).isNotNull();
        assertThat(list.getAnnotation(GetMapping.class).value()).isEmpty();
        assertThat(list.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:view')");

        Method get = PayableController.class.getMethod("get", Long.class);
        assertThat(get.getAnnotation(GetMapping.class).value()).containsExactly("/{id}");
        assertThat(get.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:view')");
    }

    @Test
    @DisplayName("写端点权限：finance:payable:manage + @Audit(approve/pay/cancel, supplier_payable)")
    void writeEndpoints_annotations() throws Exception {
        assertWrite("approve", null, "/{id}/approve", "approve");
        assertWrite("pay", null, "/{id}/pay", "pay");
        assertWrite("cancel", Map.class, "/{id}/cancel", "cancel");
    }

    private static void assertWrite(String name, Class<?> argType, String path, String auditAction)
            throws Exception {
        Method m = argType == null
                ? PayableController.class.getMethod(name, Long.class)
                : PayableController.class.getMethod(name, Long.class, argType);
        PostMapping pm = m.getAnnotation(PostMapping.class);
        assertThat(pm).as("%s 应有 @PostMapping", name).isNotNull();
        assertThat(pm.value()).containsExactly(path);
        assertThat(m.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAuthority('finance:payable:manage')");
        Audit audit = m.getAnnotation(Audit.class);
        assertThat(audit).as("%s 应有 @Audit", name).isNotNull();
        assertThat(audit.action()).isEqualTo(auditAction);
        assertThat(audit.resource()).isEqualTo("supplier_payable");
    }

    private static PayableDtos.View view() {
        return new PayableDtos.View(5L, "AP-001", 77L, 9L, new BigDecimal("100.0000"),
                "CNY", "OPEN", null, null, null, null, LocalDateTime.now());
    }
}
