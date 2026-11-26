package com.lumen.integration;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.DomainEventTypeRegistrar;
import com.lumen.extension.outbox.OutboxDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;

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
 * {@code DEAD_LETTER} ⇒ <b>事件被静默丢掉</b>。
 *
 * <p><b>为什么必须落在 bootstrap</b>: {@code CsEventTypeRegistrar}（在 lumen-cs）
 * 注册的是 {@code com.lumen.dispatch.event.ExceptionEscalatedEvent}（在 lumen-dispatch）
 * ⇒ 「每个模块测自己模块的类」这条思路<b>不成立</b>。bootstrap 是唯一依赖全部模块的
 * 模块 ⇒ 只有它能同时看见全部事件类与全部 registrar。
 *
 * <p><b>为什么不用 Spring 容器</b>: 三个 registrar 都是无依赖、无参构造
 * ⇒ 直接 {@code new} 即可 ⇒ 这是一个<b>纯单测</b>（不起 DB、不起容器、毫秒级）。
 *
 * <p><b>怎么发现事件类</b>: 用 Spring 自带的
 * {@link ClassPathScanningCandidateComponentProvider} 扫 {@code com.lumen}
 * ⇒ 自动覆盖将来新增的类 ⇒ <b>不需要手维护清单</b>（手维护的清单必然漏）。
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

    /** 扫出全部 {@link DomainEventTypeRegistrar} 实现并直接实例化（它们都是无参构造）。 */
    private static List<DomainEventTypeRegistrar> scanRegistrars() {
        List<DomainEventTypeRegistrar> result = new ArrayList<>();
        for (BeanDefinition bd : scan(typeFilter(DomainEventTypeRegistrar.class))) {
            Class<?> clazz = loadClass(bd.getBeanClassName());
            try {
                result.add((DomainEventTypeRegistrar) clazz.getDeclaredConstructor().newInstance());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("registrar 实例化失败: " + clazz.getName(), e);
            }
        }
        return result;
    }

    /** 只按类型筛选、不用默认过滤器（{@code false} ⇒ 不限 {@code @Component}）。 */
    private static TypeFilter typeFilter(Class<?> target) {
        return new AssignableTypeFilter(target);
    }

    private static Set<BeanDefinition> scan(TypeFilter filter) {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(filter);
        // ⚠ 用 findCandidateComponents(...) 而不是 scan(SCAN_ROOT):
        //   Spring 6.1.6 的 ClassPathScanningCandidateComponentProvider **没有** scan(String...)
        //   (scan 只在子类 ClassPathBeanDefinitionScanner 上) —— 旧版的 scan(...) 内部
        //   就是转调 findCandidateComponents(...), 所以两者等价。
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
     * <p>现有事件类的构造器参数类型只有 {@code Long} / {@code String} /
     * {@code Integer} / {@code BigDecimal}，且 {@code requireNonNull} 只打在
     * {@code tenantId} / {@code orderId} / {@code exceptionId} / {@code countryId} /
     * {@code approvalId} / {@code toState} / {@code snapshot} 上 ⇒ 按类型造默认值就能过。
     *
     * <p><b>遇到不认识的类型直接失败</b>（不静默跳过）—— 静默跳过会让断言②形同虚设。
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
        throw new IllegalStateException("未知的事件构造器参数类型 " + type.getName()
                + " —— 哨兵必须能实例化每个事件类, 请在本方法里补上它");
    }
}
