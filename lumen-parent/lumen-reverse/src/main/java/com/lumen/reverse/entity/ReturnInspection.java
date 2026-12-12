package com.lumen.reverse.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 质检处置 (t_return_inspection). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_return_inspection")
public class ReturnInspection extends BaseEntity {
    private Long returnOrderId;
    private Long inspectedBy;
    private String result;
    private String disposition;
    private String remark;
}
