package com.lumen.integration;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import com.lumen.extension.outbox.OutboxDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.stereotype.Component;

import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.10 —— 事件类型注册表的<b>覆盖哨兵</b>。
 *
 * <p><b>它守什么</b>: dispatcher 的 {@code parseEvent} 按 outbox 行里的
 * {@code event_type} 去注册表里找事件类; 找不到 ⇒ 抛
 * {@code Unknown event type} ⇒ 该行重试到 {@code max_retries} 后进
 * {@code DEAD_LETTER}。
 * <p>后果: 该状态<b>不会被 dispatcher 自动捞回</b>（dispatcher 取行的唯一路径是
 * {@code selectPendingBatch}, 其 WHERE 的 <b>status 条件</b>只有 {@code 'PENDING'}
 * ）⇒ 需要人工介入。
 * <p>⚠ <b>没有告警/监控</b> ⇒ 没人会收到通知, 只能靠人发现。
 * <p><b>人工怎么救</b>（运维手工重放, <b>三个条件缺一不可</b>）:
 * <ul>
 *   <li>把 {@code status} 改回 {@code PENDING};</li>
 *   <li>把 {@code next_retry_at} 拨到当前时间 —— 走<b>消费失败</b>路径死的行, 它的
 *       {@code next_retry_at} = 死亡时刻 + 退避窗口（最长 600 s）⇒ 只改 status
 *       的话当轮捞不到（仓库自己的 IT 就是这么拨的）; 走<b>回收器</b>路径死的行
 *       {@code next_retry_at} 就是当时 now, 无需拨;</li>
 *   <li>把 {@code retry_count} 归零 —— 否则只剩一次机会（再失败立刻回死信）。</li>
 * </ul>
 * 见 {@code DeliveryExceptionStateChangedEventListener} 的「人工重放」口径。
 * 行与 payload 都还在表里 —— {@code t_event_outbox} <b>虽有 {@code deleted}
 * 逻辑删除列</b>（{@code @TableLogic}）, 但<b>全仓没有任何代码删除 outbox 行</b>。
 *
 * <p><b>为什么必须落在 bootstrap</b>: {@code CsEventTypeRegistrar}（在 lumen-cs）
 * 注册的是 {@code com.lumen.dispatch.event.ExceptionEscalatedEvent}（在 lumen-dispatch）
 * ⇒ 「每个模块测自己模块的类」这条思路<b>不成立</b>。bootstrap 是唯一依赖全部模块的
 * 模块 ⇒ 只有它能同时看见全部事件类与全部 registrar。
 *
 * <p><b>为什么不用 Spring 容器</b>: 全部 registrar 都是无依赖、无参构造
 * ⇒ 直接 {@code new} 即可 ⇒ 这是一个<b>纯单测</b>（不起 DB、不起容器;
 * 实测<b>秒级</b>（同一台机器上多次实测在 1.4–2.1 s 量级浮动, 随机器负载变化
 * —— 具体数字不是契约, 不写死）。
 *
 * <p><b>怎么发现事件类</b>: 用 Spring 自带的
 * {@link ClassPathScanningCandidateComponentProvider} 扫 {@code com.lumen}
 * ⇒ 自动覆盖将来新增的类 ⇒ <b>不需要手维护清单</b>（手维护的清单必然漏）。
 *
 * <p><b>⚠ 扫描面包含 test-classes</b>: 扫描器扫的是整个 classpath 上的
 * {@code com/lumen/**}, <b>包括各模块的测试类目录</b> ⇒
 * <ul>
 *   <li>在本模块（bootstrap）的<b>测试</b>里写一个 {@link DomainEvent} 子类
 *       ⇒ 它会被扫到、但没人注册它 ⇒ <b>哨兵会红</b>
 *       （这属于<b>误报</b>, 不是真的漏注册）;</li>
 *   <li>将来若给本模块引入<b>任何模块的 test-jar</b> 依赖
 *       ⇒ 那些模块的测试里定义的 {@link DomainEvent} 子类同样会被扫到
 *       ⇒ 同上 ⇒ <b>哨兵会红</b>。</li>
 * </ul>
 */
class OutboxEventTypeRegistryTest {

    /** 全部业务模块的包都在 {@code com.lumen} 下。 */
    private static final String SCAN_ROOT = "com.lumen";

    /**
     * 断言①: 每个 {@link DomainEvent} 子类都被注册了 —— 漏注册 ⇒ 红。
     */
    @Test
    void everyDomainEventSubclass_isRegistered() {
        Set<Class<? extends DomainEvent>> scanned = scanDomainEventClasses();
        assertThat(scanned)
                .as("扫描必须真的找到事件类 —— 否则这条用例会空洞地通过")
                .isNotEmpty();

        Set<Class<? extends DomainEvent>> registered = new LinkedHashSet<>();
        for (Map.Entry<String, Class<? extends DomainEvent>> e : allRegistryEntries()) {
            registered.add(e.getValue());
        }

        Set<Class<? extends DomainEvent>> missing = new LinkedHashSet<>(scanned);
        missing.removeAll(registered);
        assertThat(missing)
                .as("这些 DomainEvent 子类没有注册事件类型 ⇒ dispatcher 认不出 ⇒ 毒丸 ⇒ "
                        + "重试到 maxRetries 后进 DEAD_LETTER ⇒ 事件被丢掉。"
                        + " 修法: 在本模块的 DomainEventTypeRegistrar 里注册它"
                        + "（lumen-extension 自带的类型则加进 OutboxDispatcher 的核心类型表）")
                .isEmpty();
    }

    /**
     * 断言②: 注册表的每个 key 必须<b>等于</b>该事件类的 {@code eventType()}。
     *
     * <p>key 就是 outbox 行里的 {@code event_type}（写侧取自
     * {@code event.eventType()}）⇒ 对不上 ⇒ dispatcher 查不到 ⇒ 毒丸。
     */
    @Test
    void everyRegisteredKey_equalsTheEventTypeOfItsClass() {
        List<Map.Entry<String, Class<? extends DomainEvent>>> entries = allRegistryEntries();
        assertThat(entries).as("注册表不能是空的").isNotEmpty();

        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<String, Class<? extends DomainEvent>> e : entries) {
            String actual = instantiate(e.getValue()).eventType();
            if (!e.getKey().equals(actual)) {
                mismatches.add(e.getKey() + " -> " + e.getValue().getName()
                        + " 但它的 eventType() 是 " + actual);
            }
        }
        assertThat(mismatches)
                .as("注册表的 key 必须等于事件类的 eventType() —— key 就是 outbox 行里的 "
                        + "event_type, 对不上 ⇒ dispatcher 认不出该类型 ⇒ 毒丸")
                .isEmpty();
    }

    /**
     * 断言③: 注册表不许指向已删除 / 不再是 {@link DomainEvent} 子类的类。
     */
    @Test
    void everyRegisteredClass_isStillAnExistingDomainEventSubclass() {
        Set<Class<? extends DomainEvent>> scanned = scanDomainEventClasses();
        List<String> orphans = new ArrayList<>();
        for (Map.Entry<String, Class<? extends DomainEvent>> e : allRegistryEntries()) {
            if (!scanned.contains(e.getValue())) {
                orphans.add(e.getKey() + " -> " + e.getValue().getName()
                        + "（这个类已不存在，或不在 " + SCAN_ROOT + " 下）");
            }
        }
        assertThat(orphans).as("注册表不许指向已删除的类").isEmpty();
    }

    /**
     * 断言④: 同一个类型字符串不许注册到两个不同的类。
     *
     * <p>合并时后者会覆盖前者 ⇒ 被覆盖那个 key 的事件会被解析成<b>错的类</b>。
     */
    @Test
    void noTypeKey_isClaimedByTwoDifferentClasses() {
        Map<String, Class<? extends DomainEvent>> byKey = new LinkedHashMap<>();
        List<String> collisions = new ArrayList<>();
        for (Map.Entry<String, Class<? extends DomainEvent>> e : allRegistryEntries()) {
            Class<? extends DomainEvent> prev = byKey.put(e.getKey(), e.getValue());
            if (prev != null && !prev.equals(e.getValue())) {
                collisions.add(e.getKey() + " 同时指向 " + prev.getName()
                        + " 和 " + e.getValue().getName());
            }
        }
        assertThat(collisions)
                .as("同一个类型字符串不能注册到两个不同的类 —— 合并时后者会覆盖前者 ⇒ "
                        + "被覆盖那个 key 的事件会被解析成错的类")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    /** 扫出全部 {@link DomainEvent} 子类（自动覆盖将来新增的）。 */
    private static Set<Class<? extends DomainEvent>> scanDomainEventClasses() {
        Set<Class<? extends DomainEvent>> result = new LinkedHashSet<>();
        for (BeanDefinition bd : scan(typeFilter(DomainEvent.class))) {
            @SuppressWarnings("unchecked")
            Class<? extends DomainEvent> clazz =
                    (Class<? extends DomainEvent>) loadClass(bd.getBeanClassName());
            result.add(clazz);
        }
        return result;
    }

    /**
     * 扫出全部 {@link DomainEventTypeRegistrar} 实现并直接实例化（它们都是无参构造）。
     *
     * <p><b>⚠ 必须校验它带 Spring stereotype</b>: 生产上 dispatcher 拿的是
     * <b>容器里</b>的 {@code List<DomainEventTypeRegistrar>} bean; 若某个实现类
     * <b>没</b>被标成 bean（漏了 {@code @Component} 之类）, 容器根本不会把它交给
     * dispatcher ⇒ 它注册的类型在生产上<b>没有注册</b> ⇒ 该类型的事件就是毒丸
     * ⇒ <b>正是这个哨兵要防的坑</b>。
     * <p>而本方法把 classpath 上<b>所有</b>实现类都 {@code new} 出来当「已注册」
     * ⇒ 不加这条校验, 生产上的洞会被哨兵判成绿 ⇒ <b>实质盲区</b>。
     * ⇒ 这里<b>直接抛异常</b>（不新加用例, 用例数保持 4）。
     *
     * <p><b>⚠ 本检查只认「类上」的 stereotype</b>: 若将来改用 {@code @Bean} 方法
     * 注册 registrar（类本身不标注解）, 本检查会<b>误判成「缺 stereotype」把哨兵
     * 打红</b> —— 而 {@code @Bean} 注册出来的 bean 恰恰是容器会当 bean 的
     * ⇒ 本检查在那条路上<b>不适用</b>。今天全仓没有 {@code @Bean} 注册
     * registrar 的写法 ⇒ 不会误报。
     */
    private static List<DomainEventTypeRegistrar> scanRegistrars() {
        List<DomainEventTypeRegistrar> result = new ArrayList<>();
        for (BeanDefinition bd : scan(typeFilter(DomainEventTypeRegistrar.class))) {
            Class<?> clazz = loadClass(bd.getBeanClassName());
            // findAnnotation 会连**元注解**一起找 ⇒ @Service / @Repository 之类
            // （它们自己标了 @Component）同样算数。
            if (AnnotationUtils.findAnnotation(clazz, Component.class) == null) {
                throw new IllegalStateException("registrar " + clazz.getName()
                        + " 没有 Spring stereotype（@Component / @Service / ...）"
                        + " ⇒ 生产上容器不会把它当 bean ⇒ dispatcher 拿不到它注册的类型"
                        + " ⇒ 该类型在生产上是未注册的 ⇒ 事件会变毒丸");
            }
            try {
                result.add((DomainEventTypeRegistrar) clazz.getDeclaredConstructor().newInstance());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("registrar 实例化失败: " + clazz.getName(), e);
            }
        }
        return result;
    }

    /**
     * 只按类型筛选 —— 构造扫描器时那个 {@code useDefaultFilters=false}
     * （即「不限定 {@code @Component}」）在 {@link #scan(TypeFilter)} 里。
     */
    private static TypeFilter typeFilter(Class<?> target) {
        return new AssignableTypeFilter(target);
    }

    /**
     * 在 {@code com.lumen} 下按给定过滤器扫描候选组件。
     *
     * <p>{@code new ClassPathScanningCandidateComponentProvider(false)} 的
     * {@code false} = <b>不用默认过滤器</b>（默认过滤器只认 {@code @Component}
     * 那类注解）⇒ 这里改成「只按类型筛选」, 不限 {@code @Component}。
     *
     * <p>⚠ 用 {@code findCandidateComponents(...)} 而不是 {@code scan(SCAN_ROOT)}:
     * Spring 6.1.6 的 {@code ClassPathScanningCandidateComponentProvider}
     * <b>没有</b> {@code scan(String...)}（{@code scan} 只在子类
     * {@code ClassPathBeanDefinitionScanner} 上）—— 旧版的 {@code scan(...)}
     * 内部就是转调 {@code findCandidateComponents(...)}, 两者等价。
     */
    private static Set<BeanDefinition> scan(TypeFilter filter) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(filter);
        return scanner.findCandidateComponents(SCAN_ROOT);
    }

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("扫描到的类加载不到: " + name, e);
        }
    }

    /**
     * 全部注册项（核心类型 + 各 registrar 的类型），<b>保持来源顺序</b>（不合并去重）
     * ⇒ 断言④要靠它发现「同一个 key 指向两个类」。
     */
    private static List<Map.Entry<String, Class<? extends DomainEvent>>> allRegistryEntries() {
        List<Map.Entry<String, Class<? extends DomainEvent>>> entries = new ArrayList<>();
        OutboxDispatcher.coreEventTypes().forEach((k, v) -> entries.add(Map.entry(k, v)));
        for (DomainEventTypeRegistrar r : scanRegistrars()) {
            r.registeredTypes().forEach((k, v) -> entries.add(Map.entry(k, v)));
        }
        return entries;
    }

    /**
     * 用「按类型造一个非空默认值」的方式实例化事件类。
     *
     * <p>现有事件类的构造器里 {@code requireNonNull} 全部落在 {@code Long} /
     * {@code String} 上（{@link #sampleValue(Class)} 对这两种类型造出来的值恒非 null）
     * ⇒ 按类型造默认值就能过。
     *
     * <p><b>遇到不认识的类型直接失败</b>（不静默跳过）—— 静默跳过会让断言②形同虚设。
     * 将来若新增的事件类带上了别的参数类型, {@link #sampleValue(Class)} 会<b>抛异常</b>
     * ⇒ 哨兵要求「显式补上这个类型」, 而不是悄悄放过。
     */
    private static DomainEvent instantiate(Class<? extends DomainEvent> clazz) {
        Constructor<?> chosen = pickConstructor(clazz);
        Class<?>[] paramTypes = chosen.getParameterTypes();
        Object[] args = new Object[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            args[i] = sampleValue(paramTypes[i]);
        }
        try {
            chosen.setAccessible(true);
            return (DomainEvent) chosen.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("事件类实例化失败: " + clazz.getName(), e);
        }
    }

    /** 优先选 {@code @JsonCreator} 标注的构造器（业务字段齐全的那个）；否则要求只有一个构造器。 */
    private static Constructor<?> pickConstructor(Class<?> clazz) {
        for (Constructor<?> c : clazz.getDeclaredConstructors()) {
            if (c.isAnnotationPresent(JsonCreator.class)) {
                return c;
            }
        }
        Constructor<?>[] all = clazz.getDeclaredConstructors();
        if (all.length != 1) {
            throw new IllegalStateException("事件类 " + clazz.getName() + " 有 " + all.length
                    + " 个构造器且没有 @JsonCreator —— 哨兵不知道该用哪个");
        }
        return all[0];
    }

    private static Object sampleValue(Class<?> type) {
        if (type == Long.class || type == long.class) return 1L;
        if (type == Integer.class || type == int.class) return 1;
        if (type == String.class) return "x";
        if (type == BigDecimal.class) return BigDecimal.ONE;
        // 4.13 询价事件带 LocalDateTime 时间字段（SLA due / occurredAt 由基类提供）
        if (type == java.time.LocalDateTime.class) return java.time.LocalDateTime.now();
        if (type == java.time.LocalDate.class) return java.time.LocalDate.now();
        throw new IllegalStateException("未知的事件构造器参数类型 " + type.getName()
                + " —— 哨兵必须能实例化每个事件类, 请在本方法里补上它");
    }
}
