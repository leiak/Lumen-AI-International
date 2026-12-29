package com.lumen.wms.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 拣货波次 / 任务 DTO 容器（4.54）. */
public final class PickWaveDtos {

    private PickWaveDtos() {}

    /** 新建拣货波次请求：同一仓库下多张 PICKING 出库单. */
    @Data
    public static class CreateWaveRequest {
        @NotNull
        private Long warehouseId;

        @NotEmpty
        private List<@NotNull Long> noteIds;

        @Size(max = 500)
        private String remark;
    }

    /** 拣货任务拣货请求. */
    @Data
    public static class PickTaskRequest {
        @NotNull
        @DecimalMin(value = "0.0001", inclusive = true)
        private BigDecimal qty;
    }

    /** 波次视图（列表不含 tasks）. */
    @Data
    public static class PickWaveVO {
        private Long id;
        private Long tenantId;
        private String waveNo;
        private Long warehouseId;
        private String status;
        private Integer taskCount;
        private String remark;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private LocalDateTime cancelledAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<PickTaskVO> tasks;
    }

    /** 拣货任务视图. */
    @Data
    public static class PickTaskVO {
        private Long id;
        private Long tenantId;
        private Long waveId;
        private Long outboundNoteId;
        private Long outboundLineId;
        private Long warehouseId;
        private Long locationId;
        private Long itemId;
        private BigDecimal qty;
        private BigDecimal pickedQty;
        private String status;
        private LocalDateTime pickedAt;
        private Integer seqNo;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
