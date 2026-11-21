package com.lumen.extension.outbox;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "lumen.outbox")
public class OutboxProperties {

    /**
     * 总开关 —— 只控制**后台轮询**, 不影响手工调用。
     *
     * <p>被它关掉的有两个入口:
     * <ul>
     *   <li>{@code OutboxDispatcher.scheduledDispatch()} —— 手工调 {@code dispatch()} 仍有效;</li>
     *   <li>{@code OutboxStaleProcessingReaper.scheduledReclaim()} —— 手工调
     *       {@code reclaimStaleProcessing()} 仍有效。</li>
     * </ul>
     *
     * <p>集成测试<b>可以</b>靠它把后台 poller 关掉, 自己做确定性派发。
     */
    private boolean enabled = true;

    /** 一批最多认领多少行。 */
    private int batchSize = 50;

    /** 后台轮询周期 (ms)。 */
    private long pollIntervalMs = 2000;

    /**
     * 单个事件的消费超时 (ms) —— dispatcher 等这一行消费结果的上限。
     *
     * <p>扮演两个角色: <b>认领预算</b>（这一轮最多认领多久）与
     * <b>行级预算</b>（每一行各自享有的消费时间, 从它提交那一刻起算）。
     *
     * <p><b>必须 &gt; 0</b>: 构造 {@code OutboxDispatcher} 时 fail-fast 校验 ——
     * 配成 0 或负数 ⇒ 认领预算恒为过期 ⇒ dispatcher <b>一行也认领不到</b>,
     * 且没有任何告警。
     * <p>（运行期 props 被改成非正数时, {@code dispatch()} 每轮会再校验一次并抛
     * {@code IllegalStateException} —— props 是可变 bean。）
     *
     * <p>超时后的记账:
     * <ul>
     *   <li>「一次都没跑」的任务 ⇒ 原样退回 {@code PENDING}, <b>不计入失败</b>
     *       （{@code retry_count} 不变）;</li>
     *   <li>跑了并成功 ⇒ 记 {@code DONE}, <b>不重投</b>;</li>
     *   <li>跑了并失败 ⇒ 记一次失败（退避重投）;</li>
     *   <li>消费方不理会中断、还在跑 ⇒ 这一行留在 {@code PROCESSING},
     *       由 {@code OutboxStaleProcessingReaper} 判龄后重投。</li>
     * </ul>
     *
     * <p>一批的墙钟上限 ≈ 2 × 本值（认领预算 + 最后一行的行级预算）；
     * 严格说还要加上「每个过期任务最多阻塞 {@code CANCEL_GRACE_MS}(5s) 的中断宽限」,
     * 最多加 {@code maxInflight} 倍。
     */
    private long dispatchTimeoutMs = 30000;

    /**
     * PROCESSING 状态的判龄阈值 (ms) —— 超过这个时长还停在 PROCESSING 的行
     * 会被 {@code OutboxStaleProcessingReaper} 退回 PENDING 重投。
     * <b>必须大于 {@link #dispatchTimeoutMs}</b>, 否则「一个 dispatcher <b>还在等的</b>行被回收重投」
     * ⇒ 同一个事件被投递两次。构造 {@code OutboxStaleProcessingReaper} 时校验。
     */
    private long processingTimeoutMs = 120000;

    /** 回收任务周期 (ms)。 */
    private long reclaimIntervalMs = 60000;
}
