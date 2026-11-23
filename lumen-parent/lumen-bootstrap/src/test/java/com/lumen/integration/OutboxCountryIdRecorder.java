package com.lumen.integration;

import com.lumen.extension.outbox.events.CountryStateChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 同步 @EventListener：{@link com.lumen.extension.outbox.OutboxDispatcher} 通过
 * {@code ApplicationEventPublisher} 同步发布事件，Spring 默认事件是同步派发，
 * 所以 dispatcher 线程会直接调用 {@link #on(CountryStateChangedEvent)}。
 *
 * <p><b>4.9 改成按 countryId 记录</b>（原来是全局计数器）：outbox 表是
 * <b>所有 IT 共享</b>的，手工 {@code dispatch()} 会把别的 IT 留下的 PENDING 行
 * 也一并捞出来消费 ⇒ 全局计数会被污染。改成记录 countryId 列表后，
 * 断言可以「只数我这次的 N 个 countryId」。
 *
 * <p>作为独立的顶层类（而非 {@code OutboxConcurrencyIT} 的 static nested
 * {@code @Component}）注册的考量同 {@link OutboxTestListener}：避免
 * {@code EventListenerMethodProcessor} 在 @SpringBootTest 上下文里漏掉
 * 嵌套类的 @EventListener 方法。
 *
 * <p><b>4.9 门禁 2 改名</b>: 原名 {@code OutboxCountingListener} 名不副实 ——
 * 它记的是 <b>countryId 列表</b>，不是「计数」（见上面那段「4.9 改成按 countryId
 * 记录」）。⇒ 改名为 {@code OutboxCountryIdRecorder}。
 */
@Component
public class OutboxCountryIdRecorder {

    private final List<Long> countryIds = new CopyOnWriteArrayList<>();

    public void clear() {
        countryIds.clear();
    }

    /** 收到过的事件对应的 countryId 列表（可能有重复）。 */
    public List<Long> getCountryIds() {
        return countryIds;
    }

    @EventListener
    public void on(CountryStateChangedEvent e) {
        countryIds.add(e.getCountryId());
    }
}
