package com.lumen.integration;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <b>故意在内部吞掉异常</b>的 {@code @EventListener}（4.9 回归护栏）。
 *
 * <p>4.9 之后，outbox 链路上的 4 个生产 listener 都改成「<b>异常原样抛回</b> dispatcher」
 * （其中 3 个是「记日志后抛回」；{@code CountryEditApprovedListener} 没有 catch，
 * 只在 {@code finally} 里清租户上下文后原样抛出）⇒ dispatcher 能记失败、能退避重投。
 * 但<b>重试链路覆盖不到内部吞异常的 listener</b> —— 异常根本没出 listener，
 * dispatcher 以为消费成功 ⇒ 行被标 {@code DONE}。
 *
 * <p>这个 listener 把「<b>重试链路覆盖不到内部吞异常的 listener</b>」这一<b>事实</b>
 * 固化成一条用例（{@code OutboxDeliverySemanticsIT.listenerSwallowsException_rowStillMarkedDone}）：
 * 它守的是 dispatcher 的「<b>listener 正常返回即 DONE</b>」这条<b>语义</b>，
 * <b>不是</b>生产 listener 的实现 —— 生产 listener 哪天加回 {@code catch}，
 * 这条用例<b>不会</b>变红（它只钉本测试自己的这个 swallowing listener）。
 *
 * <p><b>⚠ 本 bean 是顶层 {@code @Component}</b> ⇒ 会被组件扫描进<b>每一个</b> IT 上下文
 * （不只本 IT 的上下文）⇒ <b>默认状态必须无害</b>：
 * {@code shouldThrow} 默认 false ⇒ 收到事件就原样返回，<b>不抛也不吞</b>。
 *
 * <p><b>⚠ 计数与「收到哪些事件」是两回事</b>：本 bean 收到的可能是
 * <b>别的 IT 留在共享 outbox 表里的行</b>对应的事件（手工 {@code dispatch()} 会把
 * 表里所有到期的 PENDING 行都捞出来消费）⇒ 「被调用过 N 次」证明不了
 * 「本用例这一行被投递到了」⇒ 断言必须按 {@code countryId} 过滤
 * {@link #getReceived()}。
 */
@Slf4j
@Component
public class OutboxSwallowingListener {

    private final AtomicBoolean shouldThrow = new AtomicBoolean(false);
    private final AtomicInteger callCount = new AtomicInteger(0);

    /** 本 bean 收到的**全部**事件（含别的 IT 的行带来的）。 */
    private final List<CountryStateChangedEvent> received = new CopyOnWriteArrayList<>();

    public void setShouldThrow(boolean v) {
        shouldThrow.set(v);
    }

    /** 被调用的总次数 —— <b>不分</b> countryId ⇒ 混着别的 IT 的行 ⇒ 不能单独当断言依据。 */
    public int getCallCount() {
        return callCount.get();
    }

    /** 清空「收到的事件」—— 每个用例开始前调一次（{@code callCount} 不清, 它只作参考）。 */
    public void clear() {
        received.clear();
    }

    /** 本 bean 收到的事件列表（<b>可能含别的 IT 的行带来的</b> ⇒ 断言要按 countryId 过滤）。 */
    public List<CountryStateChangedEvent> getReceived() {
        return received;
    }

    @EventListener
    public void on(CountryStateChangedEvent e) {
        received.add(e);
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
