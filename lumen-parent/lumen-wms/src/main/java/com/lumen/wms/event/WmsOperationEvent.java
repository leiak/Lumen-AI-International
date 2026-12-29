package com.lumen.wms.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * WMS 库内作业事件家族（4.54）：一键一类、逐键注册，避免 outbox 毒丸.
 *
 * <p>3 个事件键：{@code wms.wave.completed} / {@code wms.move.completed} /
 * {@code wms.count.adjusted}. 子类同时提供 {@code @JsonCreator} 构造器供
 * {@code OutboxDispatcher} 用 Jackson 反序列化（FIELD 可见性 + 构造器参数绑定）.
 */
@Getter
public abstract class WmsOperationEvent extends DomainEvent {

    public static final String WAVE_COMPLETED = "wms.wave.completed";
    public static final String MOVE_COMPLETED = "wms.move.completed";
    public static final String COUNT_ADJUSTED = "wms.count.adjusted";

    private static final String AT_PICK_WAVE = "PICK_WAVE";
    private static final String AT_MOVE_ORDER = "MOVE_ORDER";
    private static final String AT_STOCK_COUNT = "STOCK_COUNT";

    private final Long tenantId;
    private final Long aggregateId;
    private final Long warehouseId;
    private final String aggregateType;

    protected WmsOperationEvent(Long tenantId, Long aggregateId, Long warehouseId, String aggregateType) {
        this.tenantId = tenantId;
        this.aggregateId = aggregateId;
        this.warehouseId = warehouseId;
        this.aggregateType = aggregateType;
    }

    @Override
    public String aggregateType() {
        return aggregateType;
    }

    @Override
    public String aggregateId() {
        return String.valueOf(aggregateId);
    }

    @Override
    public Long tenantId() {
        return tenantId;
    }

    public static WaveCompleted waveCompleted(Long tenantId, Long aggregateId, Long warehouseId,
                                              Integer taskCount) {
        return new WaveCompleted(tenantId, aggregateId, warehouseId, taskCount, AT_PICK_WAVE);
    }

    public static MoveCompleted moveCompleted(Long tenantId, Long aggregateId, Long warehouseId,
                                              Integer lineCount, BigDecimal totalQty) {
        return new MoveCompleted(tenantId, aggregateId, warehouseId, lineCount, totalQty, AT_MOVE_ORDER);
    }

    public static CountAdjusted countAdjusted(Long tenantId, Long aggregateId, Long warehouseId,
                                              Integer diffLineCount, BigDecimal totalDiffQty) {
        return new CountAdjusted(tenantId, aggregateId, warehouseId, diffLineCount, totalDiffQty,
                AT_STOCK_COUNT);
    }

    /** 波次拣货完成（全部任务 PICKED）. */
    @Getter
    public static class WaveCompleted extends WmsOperationEvent {
        private final Integer taskCount;

        @JsonCreator
        public WaveCompleted(@JsonProperty("tenantId") Long tenantId,
                             @JsonProperty("aggregateId") Long aggregateId,
                             @JsonProperty("warehouseId") Long warehouseId,
                             @JsonProperty("taskCount") Integer taskCount,
                             @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, warehouseId,
                    aggregateType == null ? AT_PICK_WAVE : aggregateType);
            this.taskCount = taskCount;
        }

        @Override
        public String eventType() {
            return WAVE_COMPLETED;
        }
    }

    /** 移库执行完成. */
    @Getter
    public static class MoveCompleted extends WmsOperationEvent {
        private final Integer lineCount;
        private final BigDecimal totalQty;

        @JsonCreator
        public MoveCompleted(@JsonProperty("tenantId") Long tenantId,
                             @JsonProperty("aggregateId") Long aggregateId,
                             @JsonProperty("warehouseId") Long warehouseId,
                             @JsonProperty("lineCount") Integer lineCount,
                             @JsonProperty("totalQty") BigDecimal totalQty,
                             @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, warehouseId,
                    aggregateType == null ? AT_MOVE_ORDER : aggregateType);
            this.lineCount = lineCount;
            this.totalQty = totalQty;
        }

        @Override
        public String eventType() {
            return MOVE_COMPLETED;
        }
    }

    /** 盘点差异调整完成. */
    @Getter
    public static class CountAdjusted extends WmsOperationEvent {
        private final Integer diffLineCount;
        private final BigDecimal totalDiffQty;

        @JsonCreator
        public CountAdjusted(@JsonProperty("tenantId") Long tenantId,
                             @JsonProperty("aggregateId") Long aggregateId,
                             @JsonProperty("warehouseId") Long warehouseId,
                             @JsonProperty("diffLineCount") Integer diffLineCount,
                             @JsonProperty("totalDiffQty") BigDecimal totalDiffQty,
                             @JsonProperty("aggregateType") String aggregateType) {
            super(tenantId, aggregateId, warehouseId,
                    aggregateType == null ? AT_STOCK_COUNT : aggregateType);
            this.diffLineCount = diffLineCount;
            this.totalDiffQty = totalDiffQty;
        }

        @Override
        public String eventType() {
            return COUNT_ADJUSTED;
        }
    }
}
