package com.lumen.procurement.security;

import com.lumen.common.exception.AuthException;
import com.lumen.common.security.JwtUtil;
import com.lumen.procurement.dto.SupplierPortalDtos;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.error.SupplierPortalErrorCode;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.mapper.SupplierUserLinkMapper;
import com.lumen.rbac.entity.SysUser;
import com.lumen.rbac.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** 4.48 供应商门户认证服务：登录 / 选择供应商 / me. */
@Service
@RequiredArgsConstructor
public class SupplierPortalAuthService {

    private static final long DEFAULT_TENANT_ID = 1L;
    private static final List<String> SUPPLIER_ROLES = List.of("supplier");
    private static final List<String> SUPPLIER_PERMS = List.of(
            "supplier:contract:view", "supplier:order:view", "supplier:payable:view");

    private final SysUserMapper userMapper;
    private final SupplierUserLinkMapper linkMapper;
    private final PurchaseSupplierMapper supplierMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public SupplierPortalDtos.LoginResponse login(SupplierPortalDtos.LoginRequest req) {
        SysUser user = userMapper.selectByUsernameAndTenant(DEFAULT_TENANT_ID, req.username());
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw err(SupplierPortalErrorCode.SUPPLIER_AUTH_INVALID);
        }
        if (!linkMapper.hasSupplierRole(user.getId())) {
            throw err(SupplierPortalErrorCode.SUPPLIER_NO_ROLE);
        }
        List<Long> supplierIds = linkMapper.listSupplierIdsForUser(user.getId());
        if (supplierIds.isEmpty()) {
            throw err(SupplierPortalErrorCode.SUPPLIER_NO_LINK);
        }
        if (supplierIds.size() == 1) {
            return issueToken(user, supplierIds.get(0));
        }
        List<SupplierPortalDtos.SupplierChoice> choices = supplierMapper.selectBatchIds(supplierIds).stream()
                .map(s -> new SupplierPortalDtos.SupplierChoice(s.getId(), s.getSupplierNo(), s.getName()))
                .toList();
        return new SupplierPortalDtos.LoginResponse(null, null, choices, user.getId(), user.getUsername(), user.getRealName());
    }

    public SupplierPortalDtos.LoginResponse selectSupplier(Long userId, Long supplierId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw err(SupplierPortalErrorCode.SUPPLIER_USER_NOT_FOUND);
        }
        if (!linkMapper.userLinkedToSupplier(userId, supplierId)) {
            throw err(SupplierPortalErrorCode.SUPPLIER_NOT_LINKED);
        }
        return issueToken(user, supplierId);
    }

    public SupplierPortalDtos.MeResponse me(Long userId, Long supplierId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw err(SupplierPortalErrorCode.SUPPLIER_USER_NOT_FOUND);
        }
        if (!linkMapper.userLinkedToSupplier(userId, supplierId)) {
            throw err(SupplierPortalErrorCode.SUPPLIER_NOT_LINKED);
        }
        PurchaseSupplier supplier = supplierMapper.selectById(supplierId);
        List<Long> ids = linkMapper.listSupplierIdsForUser(userId);
        List<SupplierPortalDtos.SupplierChoice> choices = supplierMapper.selectBatchIds(ids).stream()
                .map(s -> new SupplierPortalDtos.SupplierChoice(s.getId(), s.getSupplierNo(), s.getName()))
                .toList();
        return new SupplierPortalDtos.MeResponse(user.getId(), user.getUsername(), user.getRealName(),
                supplierId, supplier == null ? null : supplier.getName(), choices);
    }

    /** 4.48 简化刷新：从入参 token 解析 userId/tid/supplierId 重签 supplier access token. */
    public Map<String, String> refresh(String token) {
        io.jsonwebtoken.Claims claims = jwtUtil.parse(token);
        Long userId = Long.parseLong(claims.getSubject());
        Object tidObj = claims.get("tid");
        Long tenantId = (tidObj instanceof Number n) ? n.longValue()
                : (tidObj == null ? DEFAULT_TENANT_ID : Long.valueOf(tidObj.toString()));
        Object supObj = claims.get("active_supplier_id");
        Long supplierId = (supObj instanceof Number n) ? n.longValue()
                : (supObj == null ? null : Long.valueOf(supObj.toString()));
        if (supplierId == null) {
            throw err(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING);
        }
        String fresh = jwtUtil.issueToken(userId, tenantId, SUPPLIER_ROLES, SUPPLIER_PERMS,
                Map.of("active_supplier_id", supplierId), "supplier");
        return Map.of("token", fresh);
    }

    private SupplierPortalDtos.LoginResponse issueToken(SysUser user, Long supplierId) {
        Map<String, Object> extra = Map.of("active_supplier_id", supplierId);
        Long tenantId = user.getTenantId() == null ? DEFAULT_TENANT_ID : user.getTenantId();
        String token = jwtUtil.issueToken(user.getId(), tenantId, SUPPLIER_ROLES, SUPPLIER_PERMS, extra, "supplier");
        return new SupplierPortalDtos.LoginResponse(token, supplierId, null,
                user.getId(), user.getUsername(), user.getRealName());
    }

    private static AuthException err(SupplierPortalErrorCode code) {
        return new AuthException(code.getCode(), code.getMessage());
    }
}
