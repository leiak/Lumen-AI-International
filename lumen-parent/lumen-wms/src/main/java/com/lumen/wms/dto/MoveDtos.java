package com.lumen.wms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 移库单 DTO 容器（4.54）. */
public final class MoveDtos {

    private MoveDtos() {}

    /** 新建移库单请求. */
    @Data
    public static class CreateMoveRequest {
        @NotNull
        private Long warehouseId;

        @Size(max = 255)
        private String reason;

        @Size(max = 500)
        private String remark;

        @NotEmpty
        private List<@Valid MoveLineInput> lines;
    }

    /** 更新移库单请求：可改 reason/remark；lines 非空则整量替换. */
    @Data
    public static class UpdateMoveRequest {
        @Size(max = 255)
        private String reason;

        @Size(max = 500)
        private String remark;

        private List<@Valid MoveLineInput> lines;
    }

    /** 移库行输入. */
    @Data
    public static class MoveLineInput {
        @NotNull
        private Long itemId;

        @NotNull
        private Long fromLocationId;

        @NotNull
        private Long toLocationId;

        @NotNull
        @DecimalMin(value = "0.0001", inclusive = true)
        private BigDecimal qty;
    }

    /** 移库单视图（列表不含 lines）. */
    @Data
    public static class MoveOrderVO {
        private Long id;
        private Long tenantId;
        private String moveNo;
        private Long warehouseId;
        private String status;
        private String reason;
        private String remark;
        private LocalDateTime executedAt;
        private LocalDateTime cancelledAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<MoveLineVO> lines;
    }

    /** 移库行视图. */
    @Data
    public static class MoveLineVO {
        private Long id;
        private Long tenantId;
        private Long moveId;
        private Integer lineNo;
        private Long itemId;
        private Long fromLocationId;
        private Long toLocationId;
        private BigDecimal qty;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
