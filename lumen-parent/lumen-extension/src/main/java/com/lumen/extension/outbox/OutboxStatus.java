package com.lumen.extension.outbox;

/**
 * outbox 行的状态机 (4.9)。
 *
 * <pre>
 *   PENDING ──claimForProcessing──▶ PROCESSING ──消费成功──▶ DONE
 *      ▲                                │
 *      └────────消费失败 (退避重投)──────┘
 *                                       │
 *                                       └──重试次数用尽──▶ DEAD_LETTER
 *
 *   PROCESSING ──判龄超时──▶ PENDING / DEAD_LETTER   (由 OutboxStaleProcessingReaper 回收)
 * </pre>
 *
 * <p><b>失败时写回 {@code PENDING} (带退避) 或 {@code DEAD_LETTER}</b> —— 中间没有独立的
 * FAILED 态。枚举值保留只是为了不删掉已有的常量。
 */
public enum OutboxStatus {
    /** 待派发。{@code next_retry_at <= now} 时可被认领。 */
    PENDING,
    /** 已认领, 消费中。进程崩在消费中途会留在这个状态, 由回收任务退回 PENDING (重试用尽则进 DEAD_LETTER)。 */
    PROCESSING,
    /** 消费成功, 终态。 */
    DONE,
    /** 保留枚举值, 当前无任何写入路径。 */
    FAILED,
    /** 重试次数用尽, 终态。需要人工介入。 */
    DEAD_LETTER
}
