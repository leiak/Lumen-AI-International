package com.lumen.procurement.security;

import com.lumen.common.exception.AuthException;
import com.lumen.common.security.JwtUtil;
import com.lumen.procurement.error.SupplierPortalErrorCode;
import com.lumen.rbac.security.RbacUserDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 4.48 对 /api/supplier/** 注入 SupplierContext (仿 CustomerContextFilter). */
@RequiredArgsConstructor
public class SupplierContextFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            if (request.getRequestURI().startsWith("/api/supplier/")) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth == null || !(auth.getPrincipal() instanceof RbacUserDetails)) {
                    throw new AuthException(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getCode(),
                                            "需要 supplier token (aud=supplier)");
                }
                RbacUserDetails principal = (RbacUserDetails) auth.getPrincipal();
                String header = request.getHeader("Authorization");
                if (header == null || !header.startsWith("Bearer ")) {
                    throw new AuthException(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getCode(),
                                            "需要 Bearer token");
                }
                Long supplierId = jwtUtil.getActiveSupplierId(header.substring(7));
                if (supplierId == null) {
                    throw new AuthException(SupplierPortalErrorCode.SUPPLIER_CONTEXT_MISSING.getCode(),
                                            "token 缺少 active_supplier_id");
                }
                SupplierContext.set(principal.getUserId(), supplierId);
            }
            chain.doFilter(request, response);
        } finally {
            SupplierContext.clear();
        }
    }
}
