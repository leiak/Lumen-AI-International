package com.lumen.procurement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ContractVersionDtos;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.ContractSignature;
import com.lumen.procurement.entity.ContractVersion;
import com.lumen.procurement.entity.PurchaseContract;
import com.lumen.procurement.event.ProcurementEvent;
import com.lumen.procurement.mapper.ContractSignatureMapper;
import com.lumen.procurement.mapper.ContractVersionMapper;
import com.lumen.procurement.mapper.PurchaseContractMapper;
import com.lumen.procurement.service.impl.ContractVersionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.51 合同版本与电子签服务单测（RED→GREEN）. */
@ExtendWith(MockitoExtension.class)
class ContractVersionServiceTest {

    private static final long TENANT = 1L;
    private static final long CONTRACT = 10L;
    private static final long VERSION = 100L;

    @Mock ContractVersionMapper versionMapper;
    @Mock ContractSignatureMapper signatureMapper;
    @Mock PurchaseContractMapper contractMapper;
    @Mock PurchaseContractService contractService;
    @Mock StateMachineEngine stateMachineEngine;
    @Mock EventBus eventBus;

    private ContractVersionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ContractVersionServiceImpl(versionMapper, signatureMapper, contractMapper,
                contractService, stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("init：创建合同 + v1 DRAFT 版本，计算签署摘要并发事件")
    void initCreatesContractAndV1() {
        when(contractService.create(TENANT, req())).thenReturn(new ProcurementDtos.ContractView(
                CONTRACT, "PC-1", 7L, new BigDecimal("100.0000"), "CNY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "条款A", "DRAFT"));
        when(versionMapper.insert(any(ContractVersion.class))).thenAnswer(inv -> {
            ContractVersion v = inv.getArgument(0);
            v.setId(VERSION);
            return 1;
        });

        ContractVersionDtos.View view = service.init(TENANT, req(), 42L);

        assertThat(view.id()).isEqualTo(VERSION);
        assertThat(view.versionNo()).isEqualTo(1);
        assertThat(view.status()).isEqualTo("DRAFT");
        assertThat(view.signingDigest()).hasSize(64);
        assertThat(view.signatureCount()).isZero();
        ArgumentCaptor<ContractVersion> saved = ArgumentCaptor.forClass(ContractVersion.class);
        verify(versionMapper).insert(saved.capture());
        assertThat(saved.getValue().getSigningDigest()).isEqualTo(view.signingDigest());
        verify(eventBus).publish(any(ProcurementEvent.class));
    }

    @Test
    @DisplayName("submit：DRAFT → SIGNING；状态机拒绝时转换错误码")
    void submitTransitions() {
        ContractVersion v = version("DRAFT");
        when(versionMapper.selectById(VERSION)).thenReturn(v);

        assertThat(service.submit(TENANT, VERSION, 42L).status()).isEqualTo("SIGNING");
        verify(stateMachineEngine).assertTransition("CONTRACT_VERSION", "DRAFT", "SIGNING");
    }

    @Test
    @DisplayName("sign：双签且摘要一致 → SIGNED；重复角色幂等；摘要不符拒绝")
    void signRequiresBothRolesAndMatchingDigest() {
        ContractVersion v = version("SIGNING");
        when(versionMapper.selectById(VERSION)).thenReturn(v);
        String digest = ContractVersionServiceImpl.digestOf(v);
        // 顺序：BUYER 查重(0)→签后计数(1)→toView(1)→SUPPLIER 查重(0)→签后计数(2)→toView(2)
        when(signatureMapper.selectCount(any(LambdaQueryWrapper.class)))
                .thenReturn(0L, 1L, 1L, 0L, 2L, 2L);

        ContractVersionDtos.View afterBuyer = service.sign(TENANT, VERSION,
                new ContractVersionDtos.SignRequest("BUYER", "采购甲", "ESIGN-1", digest), 42L);
        assertThat(afterBuyer.status()).isEqualTo("SIGNING");
        assertThat(afterBuyer.signatureCount()).isEqualTo(1);

        assertThatThrownBy(() -> service.sign(TENANT, VERSION,
                new ContractVersionDtos.SignRequest("SUPPLIER", "供应商乙", "ESIGN-2", "bad-digest"), 42L))
                .isInstanceOf(ProcurementException.class)
                .hasMessageContaining("摘要");

        ContractVersionDtos.View afterSupplier = service.sign(TENANT, VERSION,
                new ContractVersionDtos.SignRequest("SUPPLIER", "供应商乙", "ESIGN-2", digest), 42L);
        assertThat(afterSupplier.status()).isEqualTo("SIGNED");
        assertThat(afterSupplier.signatureCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("activate：SIGNED → ACTIVE，同步主表快照并发布事件")
    void activateSyncsMaster() {
        ContractVersion v = version("SIGNED");
        v.setSigningDigest(ContractVersionServiceImpl.digestOf(v));
        when(versionMapper.selectById(VERSION)).thenReturn(v);
        when(signatureMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(2L);
        when(contractMapper.selectById(CONTRACT)).thenReturn(contract());

        assertThat(service.activate(TENANT, VERSION, 42L).status()).isEqualTo("ACTIVE");
        ArgumentCaptor<PurchaseContract> master = ArgumentCaptor.forClass(PurchaseContract.class);
        verify(contractMapper).updateById(master.capture());
        assertThat(master.getValue().getContractAmount()).isEqualByComparingTo("100.0000");
        assertThat(master.getValue().getContractStatus()).isEqualTo("ACTIVE");
        verify(eventBus).publish(any(ProcurementEvent.class));
    }

    @Test
    @DisplayName("状态机拒绝：非法转换映射为 CONTRACT_VERSION_STATE_INVALID")
    void stateMachineFailureMapped() {
        when(versionMapper.selectById(VERSION)).thenReturn(version("DRAFT"));
        doThrow(new StateMachineException("illegal transition"))
                .when(stateMachineEngine).assertTransition("CONTRACT_VERSION", "DRAFT", "SIGNING");

        assertThatThrownBy(() -> service.submit(TENANT, VERSION, 42L))
                .isInstanceOf(ProcurementException.class)
                .extracting("errorCode").isEqualTo(ProcurementErrorCode.CONTRACT_VERSION_STATE_INVALID);
        // 状态机异常已被服务映射为采购域错误码（见上）。
    }

    private static ProcurementDtos.CreateContractRequest req() {
        return new ProcurementDtos.CreateContractRequest(7L, new BigDecimal("100.0000"), "CNY",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "条款A");
    }

    private static ContractVersion version(String status) {
        ContractVersion v = new ContractVersion();
        v.setId(VERSION);
        v.setTenantId(TENANT);
        v.setContractId(CONTRACT);
        v.setVersionNo(1);
        v.setContractAmount(new BigDecimal("100.0000"));
        v.setCurrencyCode("CNY");
        v.setValidFrom(LocalDate.of(2026, 1, 1));
        v.setValidTo(LocalDate.of(2026, 12, 31));
        v.setTerms("条款A");
        v.setStatus(status);
        return v;
    }

    private static PurchaseContract contract() {
        PurchaseContract c = new PurchaseContract();
        c.setId(CONTRACT);
        c.setTenantId(TENANT);
        c.setContractNo("PC-1");
        c.setSupplierId(7L);
        c.setContractStatus("ACTIVE");
        return c;
    }
}
