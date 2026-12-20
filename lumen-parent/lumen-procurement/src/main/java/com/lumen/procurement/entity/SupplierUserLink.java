package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 4.48 供应商-登录用户绑定 (t_supplier_user_link). */
@Data
@TableName("t_supplier_user_link")
public class SupplierUserLink {
    private Long id;
    private Long tenantId;
    private Long userId;
    private Long supplierId;
    private Boolean isPrimary;
}
