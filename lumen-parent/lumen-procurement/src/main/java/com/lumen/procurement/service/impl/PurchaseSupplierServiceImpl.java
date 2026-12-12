package com.lumen.procurement.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.service.PurchaseSupplierService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/** 采购供应商服务实现. */
@Service
@RequiredArgsConstructor
public class PurchaseSupplierServiceImpl implements PurchaseSupplierService {

    private static final Set<String> CATEGORIES = Set.of(
            "FUEL", "PARTS", "PACKAGING", "MATERIAL", "AGENT", "SERVICE");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED");

    private final PurchaseSupplierMapper mapper;
    private final NumberGenerator numberGenerator;

    @Override
    @Transactional
    public ProcurementDtos.SupplierView create(Long tenantId, ProcurementDtos.CreateSupplierRequest req) {
        if (req == null || blank(req.name())) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        String category = blank(req.category()) ? "MATERIAL" : req.category();
        if (!CATEGORIES.contains(category)) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "category=" + category);
        }
        if (!blank(req.code())) {
            Long duplicate = mapper.selectCount(new LambdaQueryWrapper<PurchaseSupplier>()
                    .eq(PurchaseSupplier::getTenantId, tenantId)
                    .eq(PurchaseSupplier::getSupplierNo, req.code()));
            if (duplicate != null && duplicate > 0) {
                throw new ProcurementException(ProcurementErrorCode.DUPLICATE_SUPPLIER, req.code());
            }
        }

        String supplierNo = blank(req.code()) ? numberGenerator.generate("SUP") : req.code();
        PurchaseSupplier row = new PurchaseSupplier();
        row.setTenantId(tenantId);
        row.setSupplierNo(supplierNo);
        row.setName(req.name());
        row.setContactName(req.contactName());
        row.setContactPhone(req.contactPhone());
        row.setEmail(req.email());
        row.setCategory(category);
        row.setSupplierStatus("ACTIVE");
        row.setPaymentTerms(req.paymentTerms());
        row.setRemark(req.remark());
        mapper.insert(row);
        return toView(row);
    }

    @Override
    @Transactional
    public ProcurementDtos.SupplierView changeStatus(Long tenantId, Long supplierId, String status) {
        if (blank(status) || !STATUSES.contains(status)) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "status=" + status);
        }
        PurchaseSupplier row = require(tenantId, supplierId);
        String from = row.getSupplierStatus();
        row.setSupplierStatus(status);
        int updated = mapper.update(row, new LambdaUpdateWrapper<PurchaseSupplier>()
                .eq(PurchaseSupplier::getId, supplierId)
                .eq(PurchaseSupplier::getTenantId, tenantId)
                .eq(PurchaseSupplier::getSupplierStatus, from));
        if (updated == 0) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID, "状态并发冲突");
        }
        return toView(row);
    }

    @Override
    public ProcurementDtos.SupplierView get(Long tenantId, Long supplierId) {
        return toView(require(tenantId, supplierId));
    }

    @Override
    public List<ProcurementDtos.SupplierView> list(Long tenantId, String status) {
        LambdaQueryWrapper<PurchaseSupplier> q = new LambdaQueryWrapper<PurchaseSupplier>()
                .eq(PurchaseSupplier::getTenantId, tenantId)
                .eq(!blank(status), PurchaseSupplier::getSupplierStatus, status)
                .orderByDesc(PurchaseSupplier::getId);
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    private PurchaseSupplier require(Long tenantId, Long supplierId) {
        PurchaseSupplier row = mapper.selectOne(new LambdaQueryWrapper<PurchaseSupplier>()
                .eq(PurchaseSupplier::getTenantId, tenantId)
                .eq(PurchaseSupplier::getId, supplierId)
                .last("LIMIT 1"));
        if (row == null) throw new ProcurementException(ProcurementErrorCode.SUPPLIER_NOT_FOUND);
        return row;
    }

    private ProcurementDtos.SupplierView toView(PurchaseSupplier s) {
        return new ProcurementDtos.SupplierView(s.getId(), s.getSupplierNo(), s.getName(),
                s.getContactName(), s.getContactPhone(), s.getEmail(), s.getCategory(),
                s.getSupplierStatus(), s.getPaymentTerms(), s.getRemark());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
