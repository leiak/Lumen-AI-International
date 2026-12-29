package com.lumen.wms.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 盘点单 DTO 容器（4.54）. */
public final class StockCountDtos {

    private StockCountDtos() {}

    /** 新建盘点单请求：仓库 + 可选库位/货品范围. */
    @Data
    public static class CreateStockCountRequest {
        @NotNull
        private Long warehouseId;

        private Long scopeLocationId;

        private Long scopeItemId;

        @Size(max = 500)
        private String remark;
    }

    /** 补盘盈行请求（book_qty=0）. */
    @Data
    public static class AddCountLineRequest {
        @NotNull
        private Long locationId;

        @NotNull
        private Long itemId;

        @DecimalMin(value = "0", inclusive = true)
        private BigDecimal actualQty;

        @Size(max = 255)
        private String remark;
    }

    /** 录入/修改实盘数请求. */
    @Data
    public static class UpdateCountLineRequest {
        @NotNull
        @DecimalMin(value = "0", inclusive = true)
        private BigDecimal actualQty;

        @Size(max = 255)
        private String remark;
    }

    /** 盘点单视图（列表不含 lines）. */
    @Data
    public static class StockCountVO {
        private Long id;
        private Long tenantId;
        private String countNo;
        private Long warehouseId;
        private Long scopeLocationId;
        private Long scopeItemId;
        private String status;
        private String remark;
        private LocalDateTime startedAt;
        private LocalDateTime submittedAt;
        private LocalDateTime adjustedAt;
        private LocalDateTime closedAt;
        private LocalDateTime cancelledAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private List<StockCountLineVO> lines;
    }

    /** 盘点行视图. */
    @Data
    public static class StockCountLineVO {
        private Long id;
        private Long tenantId;
        private Long countId;
        private Integer lineNo;
        private Long locationId;
        private Long itemId;
        private BigDecimal bookQty;
        private BigDecimal actualQty;
        private BigDecimal diffQty;
        private String remark;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }
}
