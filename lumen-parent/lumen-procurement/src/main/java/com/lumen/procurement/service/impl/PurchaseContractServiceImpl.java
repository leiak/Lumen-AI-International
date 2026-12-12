package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseContract;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.mapper.PurchaseContractMapper;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.service.PurchaseContractService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 采购合同服务实现. */
@Service
@RequiredArgsConstructor
public class PurchaseContractServiceImpl implements PurchaseContractService {

    private static final String SM = "PURCHASE_CONTRACT";

    private final PurchaseContractMapper mapper;
    private final PurchaseSupplierMapper supplierMapper;
    private final NumberGenerator numberGenerator;
    private final StateMachineEngine stateMachineEngine;

    @Override
    @Transactional
    public ProcurementDtos.ContractView create(Long tenantId, ProcurementDtos.CreateContractRequest req) {
        if (req == null || req.supplierId() == null || req.validFrom() == null || req.validTo() == null) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        if (req.validTo().isBefore(req.validFrom())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_DATE_INVALID);
        }
        PurchaseSupplier supplier = requireSupplier(tenantId, req.supplierId());
        if (!"ACTIVE".equals(supplier.getSupplierStatus())) {
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_INACTIVE);
        }

        PurchaseContract row = new PurchaseContract();
        row.setTenantId(tenantId);
        row.setContractNo(numberGenerator.generate("PC"));
        row.setSupplierId(req.supplierId());
        row.setContractAmount(req.contractAmount() == null ? BigDecimal.ZERO : req.contractAmount());
        row.setCurrencyCode(req.currencyCode() == null || req.currencyCode().isBlank()
                ? "CNY" : req.currencyCode());
        row.setValidFrom(req.validFrom());
        row.setValidTo(req.validTo());
        row.setTerms(req.terms());
        row.setContractStatus("DRAFT");
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public ProcurementDtos.ContractView activate(Long tenantId, Long contractId) {
        PurchaseContract row = require(tenantId, contractId);
        String from = row.getContractStatus();
        stateMachineEngine.assertTransition(SM, from, "ACTIVE");
        PurchaseSupplier supplier = requireSupplier(tenantId, row.getSupplierId());
        if (!"ACTIVE".equals(supplier.getSupplierStatus())) {
            throw new ProcurementException(ProcurementErrorCode.SUPPLIER_INACTIVE);
        }
        if (row.getValidTo() != null && row.getValidTo().isBefore(LocalDate.now())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_DATE_INVALID, "合同已过期");
        }
        row.setContractStatus("ACTIVE");
        cas(tenantId, contractId, from, row);
        return toView(row);
    }

    @Override
    @Transactional
    public ProcurementDtos.ContractView expire(Long tenantId, Long contractId) {
        PurchaseContract row = require(tenantId, contractId);
        String from = row.getContractStatus();
        stateMachineEngine.assertTransition(SM, from, "EXPIRED");
        row.setContractStatus("EXPIRED");
        cas(tenantId, contractId, from, row);
        return toView(row);
    }

    @Override
    @Transactional
    public ProcurementDtos.ContractView voidContract(Long tenantId, Long contractId) {
        PurchaseContract row = require(tenantId, contractId);
        String from = row.getContractStatus();
        stateMachineEngine.assertTransition(SM, from, "VOID");
        row.setContractStatus("VOID");
        cas(tenantId, contractId, from, row);
        return toView(row);
    }

    @Override
    public ProcurementDtos.ContractView get(Long tenantId, Long contractId) {
        return toView(require(tenantId, contractId));
    }

    @Override
    public List<ProcurementDtos.ContractView> listBySupplier(Long tenantId, Long supplierId) {
        return mapper.selectList(new LambdaQueryWrapper<PurchaseContract>()
                        .eq(PurchaseContract::getTenantId, tenantId)
                        .eq(supplierId != null, PurchaseContract::getSupplierId, supplierId)
                        .orderByDesc(PurchaseContract::getId))
                .stream().map(this::toView).toList();
    }

    private PurchaseContract require(Long tenantId, Long contractId) {
        PurchaseContract row = mapper.selectOne(new LambdaQueryWrapper<PurchaseContract>()
                .eq(PurchaseContract::getTenantId, tenantId)
                .eq(PurchaseContract::getId, contractId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_FOUND);
        return row;
    }

    private PurchaseSupplier requireSupplier(Long tenantId, Long supplierId) {
        PurchaseSupplier supplier = supplierMapper.selectOne(new LambdaQueryWrapper<PurchaseSupplier>()
                .eq(PurchaseSupplier::getTenantId, tenantId)
                .eq(PurchaseSupplier::getId, supplierId)
                .last("LIMIT 1"));
        if (supplier == null) throw new ProcurementException(ProcurementErrorCode.SUPPLIER_NOT_FOUND);
        return supplier;
    }

    private void cas(Long tenantId, Long contractId, String from, PurchaseContract row) {
        int updated = mapper.update(row, new LambdaUpdateWrapper<PurchaseContract>()
                .eq(PurchaseContract::getId, contractId)
                .eq(PurchaseContract::getTenantId, tenantId)
                .eq(PurchaseContract::getContractStatus, from));
        if (updated == 0) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_INACTIVE, "状态并发冲突");
        }
    }

    private ProcurementDtos.ContractView toView(PurchaseContract c) {
        return new ProcurementDtos.ContractView(c.getId(), c.getContractNo(), c.getSupplierId(),
                c.getContractAmount(), c.getCurrencyCode(), c.getValidFrom(), c.getValidTo(),
                c.getTerms(), c.getContractStatus());
    }
}
