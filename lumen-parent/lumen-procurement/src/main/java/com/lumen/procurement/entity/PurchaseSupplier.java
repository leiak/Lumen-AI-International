package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 采购供应商 (t_purchase_supplier). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_purchase_supplier")
public class PurchaseSupplier extends BaseEntity {
    private String supplierNo;
    private String name;
    private String contactName;
    private String contactPhone;
    private String email;
    private String category;
    private String supplierStatus;
    private String paymentTerms;
    private String remark;
}
