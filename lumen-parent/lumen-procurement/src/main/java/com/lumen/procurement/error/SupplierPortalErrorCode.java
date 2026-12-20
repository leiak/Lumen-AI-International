package com.lumen.procurement.error;

import com.lumen.common.error.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 4.48 供应商门户认证错误码 (401_xxx 认证阶段, 与 rbac 不冲突用 401_010 起号). */
@Getter
@RequiredArgsConstructor
public enum SupplierPortalErrorCode implements ErrorCode {
    SUPPLIER_AUTH_INVALID   (401_010, "用户名或密码错误", 401),
    SUPPLIER_NO_ROLE        (401_011, "账号无供应商角色", 403),
    SUPPLIER_NO_LINK        (401_012, "账号未绑定任何供应商", 403),
    SUPPLIER_USER_NOT_FOUND (401_013, "用户不存在", 401),
    SUPPLIER_NOT_LINKED     (401_014, "账号未绑定该供应商", 403),
    SUPPLIER_CONTEXT_MISSING(401_015, "未激活供应商身份", 401),
    SUPPLIER_FORBIDDEN      (403_010, "无权访问该供应商数据", 404);

    private final int code;
    private final String message;
    private final int httpStatus;
}
