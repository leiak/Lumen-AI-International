package com.lumen.cs.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.cs.dto.CrmTicketDtos;
import com.lumen.cs.exception.CsErrorCode;
import com.lumen.cs.exception.CsException;
import com.lumen.cs.service.CrmTicketService;
import com.lumen.customer.security.CustomerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 4.64 — 门户工单控制器单测：身份强制注入（source=PORTAL、customerId 取自
 * CustomerContext）、跨客户 403、page 强制 customerId 过滤。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("CustomerTicketController 单元测试 (4.64)")
class CustomerTicketControllerTest {

    private static final long TENANT = 1L;
    private static final long PORTAL_USER = 77L;
    private static final long CUSTOMER = 42L;
    private static final long OTHER_CUSTOMER = 43L;
    private static final long TICKET_ID = 500L;

    @Mock private CrmTicketService service;

    private CustomerTicketController controller;

    @BeforeEach
    void setUp() {
        controller = new CustomerTicketController(service);
        TenantContext.set(TENANT);
        CustomerContext.set(PORTAL_USER, CUSTOMER);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        CustomerContext.clear();
    }

    @Test
    void create_forcesPortalSourceAndCustomer() {
        // body 里的 customerId/orderId/exceptionId 一律被忽略
        CrmTicketDtos.CreateRequest body = new CrmTicketDtos.CreateRequest(
                "货物破损", "箱损", "COMPLAINT", "PHONE", "HIGH",
                OTHER_CUSTOMER, 999L, 888L);
        CrmTicketDtos.View view = new CrmTicketDtos.View(TICKET_ID, "TK1", "货物破损", null,
                "COMPLAINT", "PORTAL", "HIGH", "NEW", CUSTOMER, null, null, null, null,
                false, 0, null, null, null, null, null, null, null, null, null, null,
                PORTAL_USER, null, null, null, null, null, null, null, List.of());
        when(service.create(eq(TENANT), eq(PORTAL_USER), any())).thenReturn(view);

        CrmTicketDtos.View result = controller.create(body).getData();

        assertThat(result.source()).isEqualTo("PORTAL");
        ArgumentCaptor<CrmTicketDtos.CreateRequest> cap =
                ArgumentCaptor.forClass(CrmTicketDtos.CreateRequest.class);
        verify(service).create(eq(TENANT), eq(PORTAL_USER), cap.capture());
        CrmTicketDtos.CreateRequest sent = cap.getValue();
        assertThat(sent.source()).isEqualTo("PORTAL");
        assertThat(sent.customerId()).isEqualTo(CUSTOMER);
        assertThat(sent.orderId()).isNull();
        assertThat(sent.exceptionId()).isNull();
        assertThat(sent.ticketType()).isEqualTo("COMPLAINT");
        assertThat(sent.priority()).isEqualTo("HIGH");
    }

    @Test
    void page_forcesCustomerScope() {
        when(service.page(eq(TENANT), eq(CUSTOMER), eq("NEW"), eq("HIGH"), eq("COMPLAINT"),
                eq(null), eq("货损"), eq(1L), eq(20L)))
                .thenReturn(PageResult.of(List.of(), 0, 1, 20));

        PageResult<CrmTicketDtos.View> result = controller.page(
                1, 20, "NEW", "HIGH", "COMPLAINT", "货损").getData();

        assertThat(result.getTotal()).isZero();
        verify(service).page(TENANT, CUSTOMER, "NEW", "HIGH", "COMPLAINT", null, "货损", 1, 20);
    }

    @Test
    void get_ownedTicketOk_mismatchForbidden() {
        when(service.get(TENANT, TICKET_ID))
                .thenReturn(viewOf(CUSTOMER))
                .thenReturn(viewOf(OTHER_CUSTOMER));

        CrmTicketDtos.View owned = controller.get(TICKET_ID).getData();
        assertThat(owned.customerId()).isEqualTo(CUSTOMER);

        assertThatThrownBy(() -> controller.get(TICKET_ID))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_CUSTOMER_MISMATCH));
    }

    @Test
    void rate_checksOwnershipBeforeRating() {
        when(service.get(TENANT, TICKET_ID)).thenReturn(viewOf(CUSTOMER));
        CrmTicketDtos.RateRequest req = new CrmTicketDtos.RateRequest(5, "很满意");
        CrmTicketDtos.View rated = viewOf(CUSTOMER);
        when(service.rate(TENANT, TICKET_ID, PORTAL_USER, req)).thenReturn(rated);

        CrmTicketDtos.View result = controller.rate(TICKET_ID, req).getData();
        assertThat(result).isSameAs(rated);
        verify(service).rate(TENANT, TICKET_ID, PORTAL_USER, req);

        // 跨客户：先查归属再评价 → 403，且不触达 rate
        when(service.get(TENANT, TICKET_ID)).thenReturn(viewOf(OTHER_CUSTOMER));
        assertThatThrownBy(() -> controller.rate(TICKET_ID, req))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_CUSTOMER_MISMATCH));
        verify(service).rate(TENANT, TICKET_ID, PORTAL_USER, req); // 仍只 1 次
    }

    @Test
    void comment_checksOwnershipBeforeComment() {
        when(service.get(TENANT, TICKET_ID)).thenReturn(viewOf(OTHER_CUSTOMER));
        CrmTicketDtos.CommentRequest req = new CrmTicketDtos.CommentRequest("补充：运单号 SF123");

        assertThatThrownBy(() -> controller.comment(TICKET_ID, req))
                .isInstanceOfSatisfying(CsException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CsErrorCode.TICKET_CUSTOMER_MISMATCH));
        verify(service, org.mockito.Mockito.never())
                .comment(any(), any(), any(), any());
    }

    // ---------- helpers ----------

    private static CrmTicketDtos.View viewOf(Long customerId) {
        return new CrmTicketDtos.View(TICKET_ID, "TK1", "货物破损", null, "COMPLAINT",
                "PORTAL", "HIGH", "NEW", customerId, null, null, null, null,
                false, 0, null, null, null, null, null, null, null, null, null, null,
                PORTAL_USER, null, null, null, null, null, null, null, List.of());
    }
}
