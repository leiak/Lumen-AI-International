package com.lumen.procurement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 4.52 询价受邀供应商 (t_rfq_supplier). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_rfq_supplier")
public class RfqSupplier extends BaseEntity {
    private Long rfqId;
    private Long supplierId;
}
