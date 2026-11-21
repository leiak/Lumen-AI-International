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
 *   PROCESSING ──判龄超时──▶ PENDING   (由 OutboxStaleProcessingReaper 回收)
 * </pre>
 *
 * <p><b>FAILED 从不被使用</b> —— 4.9 起失败直接写回 {@code PENDING} (带退避) 或
 * {@code DEAD_LETTER}, 中间没有独立的 FAILED 态。该枚举值保留在列里只是不删掉
 * 已有常量 (当前代码路径从未写入过 {@code FAILED}, 4.8 的 dispatcher 也是直接写
 * {@code PENDING}/{@code DEAD_LETTER})。
 */
public enum OutboxStatus {
    /** 待派发。{@code next_retry_at <= now} 时可被认领。 */
    PENDING,
    /** 已认领, 消费中。进程崩在消费中途会留在这个状态, 由回收任务退回 PENDING。 */
    PROCESSING,
    /** 消费成功, 终态。 */
    DONE,
    /** 保留枚举值, 当前无任何写入路径。 */
    FAILED,
    /** 重试次数用尽, 终态。需要人工介入。 */
    DEAD_LETTER
}
