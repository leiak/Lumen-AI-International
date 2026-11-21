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
     * 单个事件的消费超时 (ms) —— dispatcher 等 {@code Future.get} 的上限。
     * 超时 ⇒ 取消该任务 + 记一次失败 (走退避重试)。
     */
    private long dispatchTimeoutMs = 30000;

    /**
     * PROCESSING 状态的判龄阈值 (ms) —— 超过这个时长还停在 PROCESSING 的行
     * 会被 {@code OutboxStaleProcessingReaper} 退回 PENDING 重投。
     * <b>必须大于 {@link #dispatchTimeoutMs}</b>, 否则「还在跑的行被回收重投」
     * ⇒ 同一个事件被投递两次。构造 {@code OutboxStaleProcessingReaper} 时校验。
     */
    private long processingTimeoutMs = 120000;

    /** 回收任务周期 (ms)。 */
    private long reclaimIntervalMs = 60000;
}
