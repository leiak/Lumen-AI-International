package com.lumen.procurement.security;

import com.lumen.procurement.error.SupplierPortalErrorCode;
import com.lumen.common.exception.AuthException;

/** 4.48 供应商门户身份上下文 — 供应商可见性的唯一来源. */
public final class SupplierContext {
    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<Long> SUPPLIER_ID = new ThreadLocal<>();

    private SupplierContext() {}

    public static void set(Long userId, Long supplierId) {
        USER_ID.set(userId);
        SUPPLIER_ID.set(supplierId);
    }

    public static Long requireSupplierId() {
        Long id = SUPPLIER_ID.get();
        if (id == null) {
            throw new AuthException(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getCode(),
                                    SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getMessage());
        }
        return id;
    }

    public static Long requireUserId() {
        Long id = USER_ID.get();
        if (id == null) {
            throw new AuthException(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getCode(),
                                    SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getMessage());
        }
        return id;
    }

    public static void clear() {
        USER_ID.remove();
        SUPPLIER_ID.remove();
    }
}
