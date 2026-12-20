package com.lumen.procurement.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** 4.48 供应商门户认证 DTO. */
public final class SupplierPortalDtos {

    private SupplierPortalDtos() {}

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    public record SelectSupplierRequest(Long userId, Long supplierId) {}

    public record SupplierChoice(Long supplierId, String supplierNo, String name) {}

    public record LoginResponse(
            String token,
            Long activeSupplierId,
            List<SupplierChoice> choices,   // null 若单供应商
            Long userId,
            String username,
            String realName) {}

    public record MeResponse(
            Long userId,
            String username,
            String realName,
            Long activeSupplierId,
            String supplierName,
            List<SupplierChoice> choices) {}
}
