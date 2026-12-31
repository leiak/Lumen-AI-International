package com.lumen.booking.dto;

import java.time.LocalDate;

/** 集装箱登记/视图 DTO. */
public final class ContainerDtos {
    private ContainerDtos() {}

    public record CreateRequest(
            Long bookingId,
            String containerNo,
            Long blId,
            String containerTypeCode,
            String sealNo,
            Long carrierId,
            String vesselName,
            String voyageNo,
            LocalDate etd,
            LocalDate eta
    ) {}

    /**
     * 集装箱视图。Iteration 4.59 末尾纯追加管理端列表/详情需要的字段：
     * containerTypeCode/carrierId/vesselName/voyageNo/etd/eta/gateInAt/loadedAt/dischargedAt。
     */
    public record View(
            Long id,
            String containerNo,
            Long bookingId,
            Long blId,
            String currentStatus,
            String sealNo,
            String containerTypeCode,
            Long carrierId,
            String vesselName,
            String voyageNo,
            LocalDate etd,
            LocalDate eta,
            java.time.LocalDateTime gateInAt,
            java.time.LocalDateTime loadedAt,
            java.time.LocalDateTime dischargedAt
    ) {}
}
