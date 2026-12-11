package com.lumen.customs.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lumen.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/** 关务单证 (t_customs_document). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_customs_document")
public class CustomsDocument extends BaseEntity {
    private Long declarationId;
    private String docType;
    private String docNo;
    private LocalDate issueDate;
    private Long fileId;
    private String verifyStatus;
}
