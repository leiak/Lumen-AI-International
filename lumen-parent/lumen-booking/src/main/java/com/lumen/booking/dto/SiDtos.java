package com.lumen.booking.dto;

import java.math.BigDecimal;

/** 补料创建/视图 DTO. */
public final class SiDtos {
    private SiDtos() {}

    public record CreateRequest(
            Long bookingId,
            BigDecimal vgmWeightKg,
            String vgmMethod,
            String vgmCertNo,
            String amsNo,
            String ensNo,
            String afrNo,
            String isrNo,
            Boolean isDangerous
    ) {}

    /**
     * 补料视图。Iteration 4.59 末尾纯追加管理端列表/详情需要的字段：
     * vgmWeightKg/vgmMethod/amsNo/ensNo/afrNo/isrNo/submitAt/confirmAt/siCompletedAt。
     */
    public record View(
            Long id,
            String siNo,
            Long bookingId,
            String siStatus,
            String vgmCertNo,
            String rejectReason,
            Boolean isDangerous,
            BigDecimal vgmWeightKg,
            String vgmMethod,
            String amsNo,
            String ensNo,
            String afrNo,
            String isrNo,
            java.time.LocalDateTime submitAt,
            java.time.LocalDateTime confirmAt,
            java.time.LocalDateTime siCompletedAt
    ) {}
}
