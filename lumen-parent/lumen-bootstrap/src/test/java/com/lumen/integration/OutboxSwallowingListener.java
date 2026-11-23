package com.lumen.integration;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <b>故意在内部吞掉异常</b>的 {@code @EventListener}（4.9 回归护栏）。
 *
 * <p>4.9 之后，outbox 链路上的 4 个生产 listener 都改成「记日志后 <b>抛回</b> dispatcher」
 * ⇒ dispatcher 能记失败、能退避重投。但**重试链路覆盖不到内部吞异常的 listener** ——
 * 异常根本没出 listener，dispatcher 以为消费成功 ⇒ 行被标 {@code DONE}。
 *
 * <p>这个 listener 把这条事实**固化成一条用例**
 * （{@code OutboxDeliverySemanticsIT.listenerSwallowsException_rowStillMarkedDone}）：
 * 将来谁给某个 listener 加回 {@code catch} 时，这条用例会提醒他「这一条你覆盖不到」。
 */
@Slf4j
@Component
public class OutboxSwallowingListener {

    private final AtomicBoolean shouldThrow = new AtomicBoolean(false);
    private final AtomicInteger callCount = new AtomicInteger(0);

    public void setShouldThrow(boolean v) {
        shouldThrow.set(v);
    }

    public int getCallCount() {
        return callCount.get();
    }

    @EventListener
    public void on(CountryStateChangedEvent e) {
        callCount.incrementAndGet();
        if (!shouldThrow.get()) {
            return;
        }
        try {
            throw new IllegalStateException("simulated swallowed failure");
        } catch (RuntimeException ex) {
            // 故意吞掉 —— 这正是「重试链路覆盖不到」的形态
            log.warn("swallowed on purpose: {}", ex.getMessage());
        }
    }
}
