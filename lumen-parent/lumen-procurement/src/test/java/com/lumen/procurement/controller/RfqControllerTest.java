package com.lumen.procurement.controller;

import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.RfqDtos;
import com.lumen.procurement.service.RfqService;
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
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.52 询比价控制器单测：13 端点委托 + 权限/审计注解. */
@ExtendWith(MockitoExtension.class)
class RfqControllerTest {

    private static final long TENANT = 1L;
    private static final long RFQ = 500L;
    private static final long QUOTE = 900L;
    private static final long OPERATOR = 42L;

    @Mock RfqService service;
    @InjectMocks RfqController controller;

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
    @DisplayName("读端点 list/get/quotes/compare 委托 service")
    void readsDelegate() {
        when(service.list(TENANT, "OPEN")).thenReturn(List.of(view("OPEN")));
        when(service.get(TENANT, RFQ)).thenReturn(view("OPEN"));
        when(service.quotes(TENANT, RFQ, 2, 9L)).thenReturn(List.of(quoteView()));
        when(service.compare(TENANT, RFQ, 2)).thenReturn(new RfqDtos.CompareView(RFQ, 2, List.of()));

        assertThat(controller.list("OPEN").getData()).hasSize(1);
        assertThat(controller.get(RFQ).getData().id()).isEqualTo(RFQ);
        assertThat(controller.quotes(RFQ, 2, 9L).getData()).hasSize(1);
        assertThat(controller.compare(RFQ, 2).getData().rows()).isEmpty();
    }

    @Test
    @DisplayName("写端点 create/open/submit/withdraw/close/next/award/cancel/convert 委托 service")
    void writesDelegate() {
        var createReq = new RfqDtos.CreateRequest("询价", null, "CNY", LocalDateTime.now().plusDays(3),
                "备注", List.of(new RfqDtos.ItemRequest("SKU-1", "物料", BigDecimal.TEN, "EA")), List.of(9L));
        var quoteReq = new RfqDtos.SubmitQuoteRequest(9L, 7, null, "报价",
                List.of(new RfqDtos.QuoteItemRequest("SKU-1", BigDecimal.ONE)));
        var awardReq = new RfqDtos.AwardRequest(QUOTE);
        var cancelReq = new RfqDtos.CancelRequest("需求取消");

        when(service.create(TENANT, createReq, OPERATOR)).thenReturn(view("DRAFT"));
        when(service.open(TENANT, RFQ, OPERATOR)).thenReturn(view("OPEN"));
        when(service.submitQuote(eq(TENANT), eq(RFQ), eq(quoteReq), eq(OPERATOR))).thenReturn(quoteView());
        when(service.withdrawQuote(TENANT, RFQ, QUOTE, OPERATOR)).thenReturn(quoteView());
        when(service.closeRound(TENANT, RFQ, OPERATOR)).thenReturn(view("CLOSED"));
        when(service.nextRound(TENANT, RFQ, OPERATOR)).thenReturn(view("OPEN"));
        when(service.award(eq(TENANT), eq(RFQ), eq(awardReq), eq(OPERATOR))).thenReturn(view("AWARDED"));
        when(service.cancel(TENANT, RFQ, "需求取消", OPERATOR)).thenReturn(view("CANCELLED"));
        when(service.convertToPo(TENANT, RFQ, OPERATOR)).thenReturn(view("AWARDED"));

        assertThat(controller.create(createReq).getData().rfqStatus()).isEqualTo("DRAFT");
        assertThat(controller.open(RFQ).getData().rfqStatus()).isEqualTo("OPEN");
        assertThat(controller.submitQuote(RFQ, quoteReq).getData().id()).isEqualTo(QUOTE);
        assertThat(controller.withdrawQuote(RFQ, QUOTE).getData().quoteStatus()).isEqualTo("WITHDRAWN");
        assertThat(controller.closeRound(RFQ).getData().rfqStatus()).isEqualTo("CLOSED");
        assertThat(controller.nextRound(RFQ).getData().rfqStatus()).isEqualTo("OPEN");
        assertThat(controller.award(RFQ, awardReq).getData().rfqStatus()).isEqualTo("AWARDED");
        assertThat(controller.cancel(RFQ, cancelReq).getData().rfqStatus()).isEqualTo("CANCELLED");
        assertThat(controller.convertToPo(RFQ).getData().poId()).isEqualTo(700L);
        verify(service).award(TENANT, RFQ, awardReq, OPERATOR);
    }

    @Test
    @DisplayName("读端点 purchase:rfq:view；写端点 purchase:rfq:manage + @Audit")
    void annotations() throws Exception {
        String view = "hasAuthority('purchase:rfq:view')";
        String manage = "hasAuthority('purchase:rfq:manage')";
        assertPerm("list", view, false, String.class);
        assertPerm("get", view, false, Long.class);
        assertPerm("quotes", view, false, Long.class, Integer.class, Long.class);
        assertPerm("compare", view, false, Long.class, Integer.class);
        assertPerm("create", manage, true, RfqDtos.CreateRequest.class);
        assertPerm("open", manage, true, Long.class);
        assertPerm("submitQuote", manage, true, Long.class, RfqDtos.SubmitQuoteRequest.class);
        assertPerm("withdrawQuote", manage, true, Long.class, Long.class);
        assertPerm("closeRound", manage, true, Long.class);
        assertPerm("nextRound", manage, true, Long.class);
        assertPerm("award", manage, true, Long.class, RfqDtos.AwardRequest.class);
        assertPerm("cancel", manage, true, Long.class, RfqDtos.CancelRequest.class);
        assertPerm("convertToPo", manage, true, Long.class);
    }

    private void assertPerm(String name, String expected, boolean audited, Class<?>... argTypes) throws Exception {
        Method m = RfqController.class.getMethod(name, argTypes);
        PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
        assertThat(ann).as(name + " 的 @PreAuthorize").isNotNull();
        assertThat(ann.value()).isEqualTo(expected);
        Audit audit = m.getAnnotation(Audit.class);
        if (audited) {
            assertThat(audit).as(name + " 的 @Audit").isNotNull();
        } else {
            assertThat(audit).as(name + " 不应带 @Audit").isNull();
        }
    }

    private static RfqDtos.View view(String status) {
        return new RfqDtos.View(RFQ, "RFQ-1", "询价", null, "CNY", 1, null, status,
                null, null, null, 700L, null, "备注", null, List.of(), List.of(9L));
    }

    private static RfqDtos.QuoteView quoteView() {
        return new RfqDtos.QuoteView(QUOTE, RFQ, 1, 9L, new BigDecimal("10.0000"), "CNY", 7,
                null, "WITHDRAWN", 1, "报价", null, List.of());
    }
}
