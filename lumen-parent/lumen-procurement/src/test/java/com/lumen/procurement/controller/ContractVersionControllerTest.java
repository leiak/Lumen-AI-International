package com.lumen.procurement.controller;

import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.dto.ContractVersionDtos;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.service.ContractVersionService;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.51 合同版本控制器单测：端点委托 + 权限/审计注解. */
@ExtendWith(MockitoExtension.class)
class ContractVersionControllerTest {

    private static final long TENANT = 1L;
    private static final long VERSION = 100L;
    private static final long CONTRACT = 10L;
    private static final long OPERATOR = 42L;

    @Mock ContractVersionService service;
    @InjectMocks ContractVersionController controller;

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
    @DisplayName("list / get / signatures / digest 委托 service")
    void reads_delegate() {
        when(service.list(TENANT, CONTRACT, null)).thenReturn(List.of());
        when(service.get(TENANT, VERSION)).thenReturn(view("DRAFT"));
        when(service.signatures(TENANT, VERSION)).thenReturn(List.of());
        when(service.digest(TENANT, VERSION))
                .thenReturn(new ContractVersionDtos.DigestView(VERSION, "a".repeat(64)));

        assertThat(controller.list(CONTRACT, null).getData()).isEmpty();
        assertThat(controller.get(VERSION).getData().id()).isEqualTo(VERSION);
        assertThat(controller.signatures(VERSION).getData()).isEmpty();
        assertThat(controller.digest(VERSION).getData().digest()).hasSize(64);
    }

    @Test
    @DisplayName("init / amend / submit / sign / activate / void 委托 service")
    void writes_delegate() {
        var initReq = new ProcurementDtos.CreateContractRequest(7L, new BigDecimal("100"), "CNY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "条款A");
        var amendReq = new ContractVersionDtos.AmendRequest(new BigDecimal("120"), "CNY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "条款B", "调价");
        var signReq = new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-1", "d".repeat(64));

        when(service.init(TENANT, initReq, OPERATOR)).thenReturn(view("DRAFT"));
        when(service.amend(eq(TENANT), eq(CONTRACT), eq(amendReq), eq(OPERATOR))).thenReturn(view("DRAFT"));
        when(service.submit(TENANT, VERSION, OPERATOR)).thenReturn(view("SIGNING"));
        when(service.sign(eq(TENANT), eq(VERSION), eq(signReq), eq(OPERATOR))).thenReturn(view("SIGNED"));
        when(service.activate(TENANT, VERSION, OPERATOR)).thenReturn(view("ACTIVE"));
        when(service.voidVersion(TENANT, VERSION, OPERATOR)).thenReturn(view("VOID"));

        assertThat(controller.init(initReq).getData().status()).isEqualTo("DRAFT");
        assertThat(controller.amend(CONTRACT, amendReq).getData().status()).isEqualTo("DRAFT");
        assertThat(controller.submit(VERSION).getData().status()).isEqualTo("SIGNING");
        assertThat(controller.sign(VERSION, signReq).getData().status()).isEqualTo("SIGNED");
        assertThat(controller.activate(VERSION).getData().status()).isEqualTo("ACTIVE");
        assertThat(controller.voidVersion(VERSION).getData().status()).isEqualTo("VOID");
        verify(service).sign(TENANT, VERSION, signReq, OPERATOR);
    }

    @Test
    @DisplayName("读端点 purchase:contract_version:view；写端点 purchase:contract_version:sign + @Audit")
    void annotations() throws Exception {
        assertPerm("list", "hasAuthority('purchase:contract_version:view')", Long.class, String.class);
        assertPerm("get", "hasAuthority('purchase:contract_version:view')", Long.class);
        assertPerm("signatures", "hasAuthority('purchase:contract_version:view')", Long.class);
        assertPerm("digest", "hasAuthority('purchase:contract_version:view')", Long.class);
        assertPerm("init", "hasAuthority('purchase:contract_version:sign')", ProcurementDtos.CreateContractRequest.class);
        assertPerm("amend", "hasAuthority('purchase:contract_version:sign')",
                Long.class, ContractVersionDtos.AmendRequest.class);
        assertPerm("submit", "hasAuthority('purchase:contract_version:sign')", Long.class);
        assertPerm("sign", "hasAuthority('purchase:contract_version:sign')",
                Long.class, ContractVersionDtos.SignRequest.class);
        assertPerm("activate", "hasAuthority('purchase:contract_version:sign')", Long.class);
        assertPerm("voidVersion", "hasAuthority('purchase:contract_version:sign')", Long.class);
    }

    private void assertPerm(String name, String expected, Class<?>... argTypes) throws Exception {
        Method m = ContractVersionController.class.getMethod(name, argTypes);
        PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
        assertThat(ann).as(name + " 的 @PreAuthorize").isNotNull();
        assertThat(ann.value()).isEqualTo(expected);
        Audit audit = m.getAnnotation(Audit.class);
        if (!name.equals("list") && !name.equals("get")
                && !name.equals("signatures") && !name.equals("digest")) {
            assertThat(audit).as(name + " 的 @Audit").isNotNull();
        }
    }

    private static ContractVersionDtos.View view(String status) {
        return new ContractVersionDtos.View(VERSION, CONTRACT, 1, new BigDecimal("100.0000"), "CNY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "条款A", null, status,
                "d".repeat(64), 0, null, null, null);
    }
}
