package com.lumen.handling.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/** 装卸资源 (t_handling_resource). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_handling_resource")
public class HandlingResource extends BaseEntity {
    private String resourceNo;
    private String resourceType;
    private BigDecimal capacity;
    private Long transitHubId;
    private String resStatus;
    private String occupiedBy;
    private String remark;
}
