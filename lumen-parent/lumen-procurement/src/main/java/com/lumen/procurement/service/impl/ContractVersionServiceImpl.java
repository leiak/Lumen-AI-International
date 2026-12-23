package com.lumen.procurement.service.impl;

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
import com.lumen.procurement.service.ContractVersionService;
import com.lumen.procurement.service.PurchaseContractService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 4.51 采购合同电子签与版本化实现（签署摘要 + 双签 + 版本生效同步主表）. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractVersionServiceImpl implements ContractVersionService {

    private static final String SM = "CONTRACT_VERSION";
    private static final Set<String> SIGNER_ROLES = Set.of("BUYER", "SUPPLIER");
    private static final String DRAFT = "DRAFT";
    private static final String SIGNING = "SIGNING";
    private static final String SIGNED = "SIGNED";
    private static final String ACTIVE = "ACTIVE";
    private static final String SUPERSEDED = "SUPERSEDED";
    private static final String VOID = "VOID";

    private final ContractVersionMapper versionMapper;
    private final ContractSignatureMapper signatureMapper;
    private final PurchaseContractMapper contractMapper;
    private final PurchaseContractService contractService;
    private final StateMachineEngine stateMachineEngine;
    private final EventBus eventBus;

    @Override
    @Transactional
    public ContractVersionDtos.View init(Long tenantId, ProcurementDtos.CreateContractRequest req, Long operatorId) {
        ProcurementDtos.ContractView created = contractService.create(tenantId, req);
        ContractVersion v = new ContractVersion();
        v.setTenantId(tenantId);
        v.setContractId(created.id());
        v.setVersionNo(1);
        v.setContractAmount(created.contractAmount());
        v.setCurrencyCode(created.currencyCode());
        v.setValidFrom(created.validFrom());
        v.setValidTo(created.validTo());
        v.setTerms(created.terms());
        v.setStatus(DRAFT);
        v.setSigningDigest(digestOf(v));
        return insertVersion(v, operatorId);
    }

    @Override
    @Transactional
    public ContractVersionDtos.View amend(Long tenantId, Long contractId,
                                          ContractVersionDtos.AmendRequest req, Long operatorId) {
        if (req == null || req.validFrom() == null || req.validTo() == null
                || req.contractAmount() == null || req.contractAmount().signum() < 0
                || req.validTo().isBefore(req.validFrom())) {
            throw new ProcurementException(ProcurementErrorCode.PARAM_INVALID);
        }
        PurchaseContract master = requireContract(tenantId, contractId);
        ContractVersion active = activeVersion(tenantId, contractId);
        if (active == null) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_VERSION_STATE_INVALID,
                    "合同无生效版本，不可发起变更");
        }
        int nextNo = versionMapper.selectList(versionsQuery(tenantId, contractId)).stream()
                .map(ContractVersion::getVersionNo)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        ContractVersion v = new ContractVersion();
        v.setTenantId(tenantId);
        v.setContractId(master.getId());
        v.setVersionNo(nextNo);
        v.setContractAmount(req.contractAmount());
        v.setCurrencyCode(req.currencyCode() == null || req.currencyCode().isBlank()
                ? active.getCurrencyCode() : req.currencyCode());
        v.setValidFrom(req.validFrom());
        v.setValidTo(req.validTo());
        v.setTerms(req.terms());
        v.setChangeReason(truncate(req.changeReason()));
        v.setStatus(DRAFT);
        v.setSigningDigest(digestOf(v));
        return insertVersion(v, operatorId);
    }

    @Override
    @Transactional
    public ContractVersionDtos.View submit(Long tenantId, Long versionId, Long operatorId) {
        ContractVersion v = require(tenantId, versionId);
        requireState(v, DRAFT);
        assertTransition(DRAFT, SIGNING);
        v.setStatus(SIGNING);
        versionMapper.updateById(v);
        publish(v, ProcurementEvent.PU_CONTRACT_VERSION_SUBMITTED, operatorId);
        return toView(v);
    }

    @Override
    @Transactional
    public ContractVersionDtos.View sign(Long tenantId, Long versionId,
                                         ContractVersionDtos.SignRequest req, Long operatorId) {
        ContractVersion v = require(tenantId, versionId);
        requireState(v, SIGNING);
        if (req == null || !SIGNER_ROLES.contains(req.signerRole())
                || req.signerName() == null || req.signerName().isBlank()
                || req.expectedDigest() == null) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_SIGNATURE_INVALID);
        }
        String digest = digestOf(v);
        if (!digest.equalsIgnoreCase(req.expectedDigest().trim())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_SIGNATURE_INVALID,
                    "签署摘要与当前版本内容不一致");
        }
        boolean exists = signatureMapper.selectCount(new LambdaQueryWrapper<ContractSignature>()
                .eq(ContractSignature::getTenantId, tenantId)
                .eq(ContractSignature::getContractVersionId, versionId)
                .eq(ContractSignature::getSignerRole, req.signerRole())) > 0;
        if (exists) {
            log.info("contract signature: 角色已签，幂等返回 tenant={} version={} role={}",
                    tenantId, versionId, req.signerRole());
            return toView(v);
        }

        ContractSignature sig = new ContractSignature();
        sig.setTenantId(tenantId);
        sig.setContractId(v.getContractId());
        sig.setContractVersionId(v.getId());
        sig.setSignerRole(req.signerRole());
        sig.setSignerName(truncateName(req.signerName()));
        sig.setSignatureRef(truncate(req.signatureRef()));
        sig.setSignedDigest(digest);
        sig.setSignedAt(LocalDateTime.now());
        try {
            signatureMapper.insert(sig);
        } catch (DuplicateKeyException dup) {
            return toView(v);
        }

        long count = signatureMapper.selectCount(new LambdaQueryWrapper<ContractSignature>()
                .eq(ContractSignature::getTenantId, tenantId)
                .eq(ContractSignature::getContractVersionId, versionId));
        if (count >= SIGNER_ROLES.size()) {
            assertTransition(SIGNING, SIGNED);
            v.setStatus(SIGNED);
            v.setSignedAt(LocalDateTime.now());
            versionMapper.updateById(v);
            publish(v, ProcurementEvent.PU_CONTRACT_SIGNED, operatorId);
        }
        return toView(v);
    }

    @Override
    @Transactional
    public ContractVersionDtos.View activate(Long tenantId, Long versionId, Long operatorId) {
        ContractVersion v = require(tenantId, versionId);
        requireState(v, SIGNED);
        String digest = digestOf(v);
        long validSignatures = signatureMapper.selectCount(new LambdaQueryWrapper<ContractSignature>()
                .eq(ContractSignature::getTenantId, tenantId)
                .eq(ContractSignature::getContractVersionId, versionId)
                .eq(ContractSignature::getSignedDigest, digest));
        if (validSignatures < SIGNER_ROLES.size()) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_SIGNED,
                    "双签凭据不齐或摘要与当前版本不一致");
        }
        assertTransition(SIGNED, ACTIVE);
        ContractVersion previous = activeVersion(tenantId, v.getContractId());
        if (previous != null) {
            assertTransition(ACTIVE, SUPERSEDED);
            previous.setStatus(SUPERSEDED);
            versionMapper.updateById(previous);
        }
        v.setStatus(ACTIVE);
        v.setActivatedAt(LocalDateTime.now());
        versionMapper.updateById(v);

        PurchaseContract master = requireContract(tenantId, v.getContractId());
        master.setContractAmount(v.getContractAmount());
        master.setCurrencyCode(v.getCurrencyCode());
        master.setValidFrom(v.getValidFrom());
        master.setValidTo(v.getValidTo());
        master.setTerms(v.getTerms());
        master.setContractStatus(ACTIVE);
        contractMapper.updateById(master);

        publish(v, ProcurementEvent.PU_CONTRACT_VERSION_ACTIVATED, operatorId);
        return toView(v);
    }

    @Override
    @Transactional
    public ContractVersionDtos.View voidVersion(Long tenantId, Long versionId, Long operatorId) {
        ContractVersion v = require(tenantId, versionId);
        requireState(v, DRAFT, SIGNING, SIGNED);
        assertTransition(v.getStatus(), VOID);
        v.setStatus(VOID);
        versionMapper.updateById(v);
        return toView(v);
    }

    @Override
    public List<ContractVersionDtos.View> list(Long tenantId, Long contractId, String status) {
        return versionMapper.selectList(new LambdaQueryWrapper<ContractVersion>()
                        .eq(ContractVersion::getTenantId, tenantId)
                        .eq(contractId != null, ContractVersion::getContractId, contractId)
                        .eq(status != null && !status.isBlank(), ContractVersion::getStatus, status)
                        .orderByDesc(ContractVersion::getId))
                .stream().map(this::toView).toList();
    }

    @Override
    public ContractVersionDtos.View get(Long tenantId, Long versionId) {
        return toView(require(tenantId, versionId));
    }

    @Override
    public List<ContractVersionDtos.SignatureView> signatures(Long tenantId, Long versionId) {
        require(tenantId, versionId);
        return signatureMapper.selectList(new LambdaQueryWrapper<ContractSignature>()
                        .eq(ContractSignature::getTenantId, tenantId)
                        .eq(ContractSignature::getContractVersionId, versionId)
                        .orderByAsc(ContractSignature::getId))
                .stream()
                .map(s -> new ContractVersionDtos.SignatureView(s.getId(), s.getContractVersionId(),
                        s.getSignerRole(), s.getSignerName(), s.getSignatureRef(),
                        s.getSignedDigest(), s.getSignedAt()))
                .toList();
    }

    @Override
    public ContractVersionDtos.DigestView digest(Long tenantId, Long versionId) {
        ContractVersion v = require(tenantId, versionId);
        String digest = digestOf(v);
        if (!digest.equals(v.getSigningDigest())) {
            v.setSigningDigest(digest);
            versionMapper.updateById(v);
        }
        return new ContractVersionDtos.DigestView(v.getId(), digest);
    }

    @Override
    public void assertActiveSigned(Long tenantId, Long contractId) {
        List<ContractVersion> versions = versionMapper.selectList(versionsQuery(tenantId, contractId));
        if (versions.isEmpty()) return; // 存量合同（无版本记录）维持 V54 原逻辑
        ContractVersion active = versions.stream()
                .filter(v -> ACTIVE.equals(v.getStatus()))
                .findFirst()
                .orElseThrow(() -> new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_SIGNED,
                        "合同无生效版本"));
        String digest = digestOf(active);
        long validSignatures = signatureMapper.selectCount(new LambdaQueryWrapper<ContractSignature>()
                .eq(ContractSignature::getTenantId, tenantId)
                .eq(ContractSignature::getContractVersionId, active.getId())
                .eq(ContractSignature::getSignedDigest, digest));
        if (validSignatures < SIGNER_ROLES.size()) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_SIGNED,
                    "合同生效版本未完成双签或摘要不匹配");
        }
    }

    /** 规范化版本内容 SHA-256（小写 hex）；供签署方核对与防错版校验. */
    public static String digestOf(ContractVersion v) {
        String canonical = String.join("|",
                String.valueOf(v.getTenantId()),
                String.valueOf(v.getContractId()),
                String.valueOf(v.getVersionNo()),
                v.getContractAmount() == null ? "" : v.getContractAmount().toPlainString(),
                v.getCurrencyCode() == null ? "" : v.getCurrencyCode(),
                v.getValidFrom() == null ? "" : v.getValidFrom().toString(),
                v.getValidTo() == null ? "" : v.getValidTo().toString(),
                v.getTerms() == null ? "" : v.getTerms());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) hex.append(Character.forDigit((b >> 4) & 0xF, 16))
                    .append(Character.forDigit(b & 0xF, 16));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    // ==================== helpers ====================

    private ContractVersionDtos.View insertVersion(ContractVersion v, Long operatorId) {
        try {
            versionMapper.insert(v);
        } catch (DuplicateKeyException dup) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_VERSION_ACTIVE_EXISTS,
                    "合同版本已存在: contractId=" + v.getContractId() + " versionNo=" + v.getVersionNo());
        }
        publish(v, ProcurementEvent.PU_CONTRACT_VERSION_CREATED, operatorId);
        return toView(v);
    }

    private ContractVersion require(Long tenantId, Long versionId) {
        ContractVersion v = versionMapper.selectById(versionId);
        if (v == null || !tenantId.equals(v.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_VERSION_NOT_FOUND);
        }
        return v;
    }

    private PurchaseContract requireContract(Long tenantId, Long contractId) {
        PurchaseContract c = contractMapper.selectById(contractId);
        if (c == null || !tenantId.equals(c.getTenantId())) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_NOT_FOUND);
        }
        return c;
    }

    private static LambdaQueryWrapper<ContractVersion> versionsQuery(Long tenantId, Long contractId) {
        return new LambdaQueryWrapper<ContractVersion>()
                .eq(ContractVersion::getTenantId, tenantId)
                .eq(ContractVersion::getContractId, contractId);
    }

    private ContractVersion activeVersion(Long tenantId, Long contractId) {
        return versionMapper.selectOne(new LambdaQueryWrapper<ContractVersion>()
                .eq(ContractVersion::getTenantId, tenantId)
                .eq(ContractVersion::getContractId, contractId)
                .eq(ContractVersion::getStatus, ACTIVE)
                .last("LIMIT 1"));
    }

    private void requireState(ContractVersion v, String... allowed) {
        for (String s : allowed) if (s.equals(v.getStatus())) return;
        throw new ProcurementException(ProcurementErrorCode.CONTRACT_VERSION_STATE_INVALID,
                "当前状态=" + v.getStatus());
    }

    private void assertTransition(String from, String to) {
        try {
            stateMachineEngine.assertTransition(SM, from, to);
        } catch (StateMachineException e) {
            throw new ProcurementException(ProcurementErrorCode.CONTRACT_VERSION_STATE_INVALID,
                    "状态机 [" + SM + "] 不允许 " + from + " → " + to + "：" + e.getMessage());
        }
    }

    private void publish(ContractVersion v, String eventType, Long operatorId) {
        eventBus.publish(ProcurementEvent.of(eventType, v.getTenantId(), v.getId(),
                v.getStatus(), v.getContractAmount(),
                operatorId == null ? v.getChangeReason() : "operator=" + operatorId));
    }

    private ContractVersionDtos.View toView(ContractVersion v) {
        Integer count = Math.toIntExact(signatureMapper.selectCount(new LambdaQueryWrapper<ContractSignature>()
                .eq(ContractSignature::getTenantId, v.getTenantId())
                .eq(ContractSignature::getContractVersionId, v.getId())));
        return new ContractVersionDtos.View(v.getId(), v.getContractId(), v.getVersionNo(),
                v.getContractAmount(), v.getCurrencyCode(), v.getValidFrom(), v.getValidTo(),
                v.getTerms(), v.getChangeReason(), v.getStatus(), v.getSigningDigest(), count,
                v.getSignedAt(), v.getActivatedAt(), v.getCreatedAt());
    }

    private static String truncate(String s) {
        return s == null ? null : (s.length() > 255 ? s.substring(0, 255) : s);
    }

    private static String truncateName(String s) {
        return s.length() > 64 ? s.substring(0, 64) : s;
    }
}
