package com.lumen.procurement.service;

import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseContract;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.mapper.PurchaseContractMapper;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.service.impl.PurchaseContractServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 采购合同单测. */
@ExtendWith(MockitoExtension.class)
class PurchaseContractServiceTest {

    @Mock private PurchaseContractMapper mapper;
    @Mock private PurchaseSupplierMapper supplierMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;

    private PurchaseContractService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseContractServiceImpl(mapper, supplierMapper, numberGenerator, stateMachineEngine);
    }

    @Test
    @DisplayName("创建合同：PC 编号 + DRAFT")
    void create() {
        when(supplierMapper.selectOne(any())).thenReturn(supplier("ACTIVE"));
        when(numberGenerator.generate("PC")).thenReturn("PC-001");
        when(mapper.insert(any(PurchaseContract.class))).thenReturn(1);

        ProcurementDtos.ContractView view = service.create(1L,
                new ProcurementDtos.CreateContractRequest(9L, BigDecimal.valueOf(50000), "CNY",
                        LocalDate.now(), LocalDate.now().plusYears(1), "年度框架"));

        assertThat(view.contractNo()).isEqualTo("PC-001");
        assertThat(view.status()).isEqualTo("DRAFT");
        assertThat(view.currencyCode()).isEqualTo("CNY");
    }

    @Test
    @DisplayName("合同日期倒挂被拒")
    void dateInvalidRejected() {
        assertThatThrownBy(() -> service.create(1L,
                new ProcurementDtos.CreateContractRequest(9L, BigDecimal.TEN, "CNY",
                        LocalDate.now().plusDays(2), LocalDate.now(), null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.CONTRACT_DATE_INVALID.getCode());
    }

    @Test
    @DisplayName("停用供应商不能签合同")
    void inactiveSupplierRejected() {
        when(supplierMapper.selectOne(any())).thenReturn(supplier("SUSPENDED"));

        assertThatThrownBy(() -> service.create(1L,
                new ProcurementDtos.CreateContractRequest(9L, BigDecimal.TEN, "CNY",
                        LocalDate.now(), LocalDate.now().plusDays(30), null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.SUPPLIER_INACTIVE.getCode());
    }

    @Test
    @DisplayName("合同生效：DRAFT→ACTIVE")
    void activate() {
        when(mapper.selectOne(any())).thenReturn(contract("DRAFT"));
        when(supplierMapper.selectOne(any())).thenReturn(supplier("ACTIVE"));
        when(mapper.update(any(PurchaseContract.class), any())).thenReturn(1);

        ProcurementDtos.ContractView view = service.activate(1L, 5L);

        assertThat(view.status()).isEqualTo("ACTIVE");
        verify(stateMachineEngine, times(1)).assertTransition("PURCHASE_CONTRACT", "DRAFT", "ACTIVE");
    }

    @Test
    @DisplayName("已过期合同不能生效")
    void expiredContractRejected() {
        PurchaseContract c = contract("DRAFT");
        c.setValidTo(LocalDate.now().minusDays(1));
        when(mapper.selectOne(any())).thenReturn(c);
        when(supplierMapper.selectOne(any())).thenReturn(supplier("ACTIVE"));

        assertThatThrownBy(() -> service.activate(1L, 5L))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.CONTRACT_DATE_INVALID.getCode());
    }

    @Test
    @DisplayName("合同作废：ACTIVE→VOID")
    void voidContract() {
        when(mapper.selectOne(any())).thenReturn(contract("ACTIVE"));
        when(mapper.update(any(PurchaseContract.class), any())).thenReturn(1);

        ProcurementDtos.ContractView view = service.voidContract(1L, 5L);

        assertThat(view.status()).isEqualTo("VOID");
        verify(stateMachineEngine, times(1)).assertTransition("PURCHASE_CONTRACT", "ACTIVE", "VOID");
    }

    private PurchaseSupplier supplier(String status) {
        PurchaseSupplier s = new PurchaseSupplier();
        s.setId(9L);
        s.setTenantId(1L);
        s.setSupplierStatus(status);
        return s;
    }

    private PurchaseContract contract(String status) {
        PurchaseContract c = new PurchaseContract();
        c.setId(5L);
        c.setTenantId(1L);
        c.setContractNo("PC-001");
        c.setSupplierId(9L);
        c.setContractAmount(BigDecimal.TEN);
        c.setCurrencyCode("CNY");
        c.setValidFrom(LocalDate.now().minusDays(1));
        c.setValidTo(LocalDate.now().plusDays(30));
        c.setContractStatus(status);
        return c;
    }
}
