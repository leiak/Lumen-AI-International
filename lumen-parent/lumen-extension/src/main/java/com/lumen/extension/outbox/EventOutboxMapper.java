package com.lumen.extension.outbox;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface EventOutboxMapper extends BaseMapper<EventOutbox> {

    /**
     * ① 选候选 —— **不加锁**, 只挑出「看起来该派发」的行。
     *
     * <p>认领由 {@link #claimForProcessing(Long)} 用条件 UPDATE 做 (rowsAffected 判据),
     * 所以这里不需要 {@code FOR UPDATE SKIP LOCKED} (4.8 用的是行锁, 4.9 换掉)。
     *
     * <p><b>时钟</b>: {@code next_retry_at} 与 {@code #{now}} <b>都是 JVM 时钟</b> ⇒ 同源。
     * 写侧是 {@code DefaultEventBus.publish} 的 {@code event.getOccurredAt()}
     * ({@code DomainEvent.occurredAt = LocalDateTime.now()}) 与 dispatcher 的退避计算
     * (也是 {@code LocalDateTime.now()}) ⇒ 应用机与 DB 机的时钟漂移<b>不影响</b>派发时机。
     *
     * <p><b>关于 {@code @InterceptorIgnore(tenantLine = "true")}</b>:
     * {@code t_event_outbox.tenant_id} <b>可空</b> (V7 迁移里「跨租户事件留 NULL」),
     * 若租户拦截器生效会加上 {@code tenant_id = ?} 把跨租户事件全过滤掉。
     * 当前仓库里 {@code MybatisPlusConfig} 的 {@code ignoreTable} 已经把
     * {@code t_event_outbox} 显式豁免了, 所以拦截器本来就不会改写这几条 SQL;
     * 这里保留 {@code @InterceptorIgnore} 是**显式声明**「这几条 SQL 不受租户过滤」,
     * 避免将来有人改 {@code ignoreTable} 时静默漏掉跨租户事件。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
        SELECT * FROM t_event_outbox
        WHERE status = 'PENDING' AND next_retry_at <= #{now} AND deleted = 0
        ORDER BY id
        LIMIT #{batchSize}
    """)
    List<EventOutbox> selectPendingBatch(@Param("batchSize") int batchSize,
                                          @Param("now") LocalDateTime now);

    /**
     * ② 认领 —— 把一行从 PENDING 推进到 PROCESSING。
     *
     * <p><b>rowsAffected 判据</b>: ==1 ⇒ 这一行归我; ==0 ⇒ 已经被别的 dispatcher
     * 抢走了, 跳过。<b>这就是「同一行只会被一个 dispatcher 处理」的保证</b>
     * (取代 4.8 的 {@code FOR UPDATE SKIP LOCKED} 行锁)。
     *
     * <p><b>updated_at</b>: 本方法<b>不显式写 updated_at</b> ⇒ MySQL 的
     * {@code ON UPDATE CURRENT_TIMESTAMP} 把它刷成 <b>DB 时钟</b>
     * ⇒ {@link OutboxStaleProcessingReaper} 的判龄 ({@code updated_at} vs {@code NOW()})
     * 两边同源。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'PROCESSING'
        WHERE id = #{id} AND status = 'PENDING' AND deleted = 0
    """)
    int claimForProcessing(@Param("id") Long id);

    /**
     * ③-成功: 标 DONE。
     *
     * <p>{@code WHERE status = 'PROCESSING'} 是<b>最后一道闸</b>:
     * 只有还停在 PROCESSING 的行才能被改成 DONE ⇒ 已被回收任务退回 PENDING 的行
     * 不会被这里覆盖。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'DONE', processed_at = #{processedAt}
        WHERE id = #{id} AND status = 'PROCESSING'
    """)
    int markDone(@Param("id") Long id, @Param("processedAt") LocalDateTime processedAt);

    /**
     * ③-失败: 记一次失败。
     *
     * <p>{@code status} 由调用方决定: {@code PENDING} (还能重试) 或
     * {@code DEAD_LETTER} (达到 max_retries)。
     *
     * <p>{@code next_retry_at} 是 <b>JVM 时钟</b> (退避计算的结果),
     * 与 {@link #selectPendingBatch} 的比较同源。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = #{status},
            retry_count = #{retryCount},
            last_error = #{lastError},
            next_retry_at = #{nextRetryAt}
        WHERE id = #{id} AND status = 'PROCESSING'
    """)
    int markFailed(@Param("id") Long id,
                   @Param("status") String status,
                   @Param("retryCount") int retryCount,
                   @Param("lastError") String lastError,
                   @Param("nextRetryAt") LocalDateTime nextRetryAt);

    /**
     * ④ 回收陈旧的 PROCESSING 行。
     *
     * <p><b>判龄两边都是 DB 时钟</b>: {@code updated_at} 由
     * {@link #claimForProcessing(Long)} 的 {@code ON UPDATE CURRENT_TIMESTAMP}
     * 写成 DB 时钟, 这里拿 DB 自己的 {@code NOW()} 减阈值去比 ⇒ 同源,
     * 不受应用机时钟漂移影响。
     *
     * <p>{@code next_retry_at = #{now}} 是 <b>JVM 时钟</b> (退回 PENDING 后立即可重投)
     * ⇒ 与 {@link #selectPendingBatch} 的比较同源。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'PENDING', next_retry_at = #{now}
        WHERE status = 'PROCESSING'
          AND updated_at < DATE_SUB(NOW(), INTERVAL #{timeoutSeconds} SECOND)
          AND deleted = 0
    """)
    int reclaimStaleProcessing(@Param("now") LocalDateTime now,
                                @Param("timeoutSeconds") int timeoutSeconds);
}
