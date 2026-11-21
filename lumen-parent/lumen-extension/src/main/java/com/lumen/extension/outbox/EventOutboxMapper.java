package com.lumen.extension.outbox;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * outbox 表的 mapper —— 4.9 的 dispatcher 用的一共 5 条 raw SQL
 * (1 条 SELECT 选候选 + 4 条条件 UPDATE)。
 *
 * <p><b>注意</b>: 这 4 条 UPDATE 都是 raw SQL, <b>不走</b> MyBatis-Plus 的实体更新路径
 * ⇒ 归属判据是 {@code WHERE} 里的 status 条件 + 认领那道 {@code version} 闸,
 * <b>不是</b> MyBatis-Plus 的乐观锁插件（{@code @Version} 对 raw SQL 不起作用）。
 * <p>{@code version} 列<b>只有「认领」这一条</b>会改 ({@code version = version + 1})
 * ⇒ 它是「<b>认领这一动作的独占令牌</b>」: 认领成功一次就把令牌换掉 ⇒ 手里握着
 * <b>旧快照</b>的 dispatcher 再来认领会 {@code rowsAffected == 0} ⇒ 直接跳过
 * ⇒ 它那份陈旧的 {@code retry_count} 快照<b>没有机会写回</b>。
 * <p>（{@code markDone} / {@code markFailed} / {@code reclaimStaleProcessing}
 * <b>都不改</b> {@code version} —— 这是有意的: 令牌只由「谁在处理这一行」驱动。）
 */
@Mapper
public interface EventOutboxMapper extends BaseMapper<EventOutbox> {

    /**
     * ① 选候选 —— **不加锁**, 只挑出「看起来该派发」的行。
     *
     * <p>认领由 {@link #claimForProcessing(Long, Integer)} 用条件 UPDATE 做 (rowsAffected 判据),
     * 所以这里不需要 {@code FOR UPDATE SKIP LOCKED} (4.8 用的是行锁, 4.9 换掉)。
     *
     * <p><b>时钟</b>: {@code next_retry_at} 与 {@code #{now}} <b>都是 JVM 时钟</b> ⇒ 同源。
     * 写侧是 {@code DefaultEventBus.publish} 的 {@code event.getOccurredAt()}
     * ({@code DomainEvent.occurredAt = LocalDateTime.now()}) 与 dispatcher 的退避计算
     * (也是 {@code LocalDateTime.now()}) ⇒ 应用机与 DB 机的时钟漂移<b>不影响</b>派发时机。
     *
     * <p><b>排序与索引</b>: {@code ORDER BY next_retry_at, id} —— V7 的索引是
     * {@code KEY idx_status_next_retry (status, next_retry_at)}, 而 InnoDB 的二级索引叶子节点
     * <b>隐含主键</b> ⇒ 该索引实际是 {@code (status, next_retry_at, id)} 有序的 ⇒
     * WHERE 的范围扫描与 ORDER BY <b>共用同一个索引</b>, 不产生 filesort, 且 {@code LIMIT}
     * 能提前终止扫描 (排 {@code id} 则拿不到顺序, 每次 poll 都要对全部到期行做一次排序)。
     * 语义上也更对: <b>先派发到期最早</b>的行。
     *
     * <p><b>⚠ 多实例部署的 NTP 依赖</b>: 上面说的「同源」严格讲只保证
     * 「<b>同一台机器内</b> JVM 时钟 vs DB 时钟」。多实例部署时 {@code next_retry_at}
     * 可能由回收器所在的实例用<b>它自己的</b> JVM 时钟写入, 却被<b>另一台</b>实例的
     * dispatcher 用<b>它自己的</b> JVM 时钟去比较 ⇒ 应用机之间需要 NTP 同步。
     * (4.9 相比 4.8 的「拿 JVM 写的值去比 DB 的 {@code NOW()}」是改善。)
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
        ORDER BY next_retry_at, id
        LIMIT #{batchSize}
    """)
    List<EventOutbox> selectPendingBatch(@Param("batchSize") int batchSize,
                                          @Param("now") LocalDateTime now);

    /**
     * ② 认领 —— 把一行从 PENDING 推进到 PROCESSING。
     *
     * <p><b>rowsAffected 判据</b>: ==1 ⇒ 这一行归我; ==0 ⇒ 已经被别的 dispatcher
     * 抢走了（或你手里的版本快照已陈旧）, 跳过。<b>这就是「同一行只会被一个 dispatcher
     * 处理」的保证</b> (取代 4.8 的 {@code FOR UPDATE SKIP LOCKED} 行锁)。
     *
     * <p><b>乐观版本闸 (4.9 round 5)</b>: WHERE 里多了 {@code AND version = #{version}}
     * —— {@code version} 取自候选查询那一刻的快照（{@code SELECT *} 读出来的 {@code version} 列）。
     * 认领成功时 {@code SET version = version + 1} ⇒ 这一行的「认领令牌」被换掉了。
     * <p><b>为什么必须有它</b>: 没有它时, 两个 dispatcher 在同一轮 poll 里可能都把同一行
     * 选进候选; A 先认领、消费失败、把 {@code retry_count} 写成 2 并退回 PENDING;
     * B 手里还是<b>候选查询那一刻的快照</b>（{@code retry_count=1}）⇒ B 的认领
     * （WHERE 只有 {@code status='PENDING'}）会<b>无视 {@code next_retry_at}</b> 成功
     * ⇒ B 用快照算 {@code 1+1=2} 写回 ⇒ <b>这次失败没有被计数</b> ⇒
     * {@code max_retries} 的预算被突破、已用掉的预算甚至会被「退还」（写成更小的值）;
     * 而且 {@code next_retry_at} 的退避阶梯对「已选中未认领」的行<b>完全无效</b>。
     * <p>加上版本闸之后: B 的认领因为版本不匹配而失败（{@code rowsAffected == 0}）⇒
     * B 直接跳过这一行 ⇒ 它那份陈旧快照<b>没有机会写回</b>。
     * <p>（{@code version} 列是 V7 迁移里就有的 {@code INT NOT NULL DEFAULT 0};
     * {@code BaseEntity} 里已有 {@code @Version private Integer version} ⇒
     * {@code SELECT *} 就能读到, 不需要改表。）
     *
     * <p><b>updated_at</b>: 本方法<b>不显式写 updated_at</b> ⇒ MySQL 的
     * {@code ON UPDATE CURRENT_TIMESTAMP} 把它刷成 <b>DB 时钟</b>
     * ⇒ {@link OutboxStaleProcessingReaper} 的判龄 ({@code updated_at} vs {@code NOW()})
     * 两边同源。
     *
     * <p><b>前提: MySQL 只在「行真的变了」时才刷新 {@code ON UPDATE CURRENT_TIMESTAMP}
     * 列</b>。这里成立是因为 {@code SET status = 'PROCESSING' WHERE status = 'PENDING'}
     * <b>必然</b>改变 {@code status} 列 ⇒ 行确实变了 ⇒ {@code updated_at} 被刷成 DB 时钟。
     *
     * <p><b>⚠ 不得改用 MyBatis-Plus 的 {@code updateById} 之类路径推进到 PROCESSING</b>
     * —— 那条路径会被 {@code MyMetaObjectHandler} 显式写入 <b>JVM</b> 时钟的 {@code updated_at},
     * 破坏「判龄两边都是 DB 时钟」的同源性。
     * (这是全仓库<b>第一处</b>依赖 {@code ON UPDATE CURRENT_TIMESTAMP} 自动刷新的地方 ——
     * 仓库里既有的 MP 更新路径每次都显式写 {@code updated_at}, 所以将来最容易在这里踩坑。)
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'PROCESSING', version = version + 1
        WHERE id = #{id} AND status = 'PENDING' AND deleted = 0 AND version = #{version}
    """)
    int claimForProcessing(@Param("id") Long id, @Param("version") Integer version);

    /**
     * ③-成功: 标 DONE。
     *
     * <p>{@code WHERE status = 'PROCESSING'} 是<b>最后一道闸</b>:
     * 只有还停在 PROCESSING 的行才能被改成 DONE ⇒ 已被回收任务退回 PENDING 的行
     * 不会被这里覆盖。
     *
     * <p>{@code AND deleted = 0} ⇒ 软删 (逻辑删除) 的行不会被标 DONE。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'DONE', processed_at = #{processedAt}
        WHERE id = #{id} AND status = 'PROCESSING' AND deleted = 0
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
     *
     * <p><b>{@code last_error} 是「追加」而不是「覆盖」</b>（4.9 round 5）:
     * {@code CONCAT(COALESCE(CONCAT(last_error, ' | '), ''), COALESCE(#{lastError}, ''))}
     * ⇒ 一次真实失败写下的根因不会被后续的「退回（一次都没跑）」覆盖掉
     * —— 这与 {@link #reclaimStaleProcessing(LocalDateTime, int)} 的追加语义对齐。
     * <p><b>⚠ {@code COALESCE(#{lastError}, '')} 不能省</b>: MySQL 的
     * {@code CONCAT('abc', NULL)} 返回 <b>NULL</b> ⇒ 那样会把 {@code last_error}
     * 整个抹成 NULL。
     * <p><b>长度上界</b>: 外层 {@code LEFT(..., 1000)} ⇒ <b>列值恒 ≤ 1000 字符</b>
     * ⇒ 不会撑爆 {@code TEXT} (MySQL 上限 65535 字节; utf8mb4 下约 16K 字符)。
     * 之所以需要这个上限: 「一次都没跑」的退回路径（dispatcher 的
     * {@code releaseWithoutAttempt}）<b>不增加 retry_count</b> ⇒ 它可以重复任意多次
     * ⇒ 没有这个上限时 {@code last_error} 会被无限追加。
     * （{@code LEFT} 保留的是<b>头部</b> ⇒ 最老的那条错误 —— 通常就是根因 —— 不会被挤掉。）
     * <p><b>调用方仍要自己截断自己那份</b>: 该列是 {@code TEXT},
     * 非 strict 模式下会被 MySQL 静默截断、strict 模式下会直接报错 ⇒
     * 调用方必须先截断 (dispatcher 截到 1000 字符)。
     *
     * <p>{@code AND deleted = 0} ⇒ 软删的行不会被记失败。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = #{status},
            retry_count = #{retryCount},
            last_error = LEFT(CONCAT(COALESCE(CONCAT(last_error, ' | '), ''),
                                    COALESCE(#{lastError}, '')), 1000),
            next_retry_at = #{nextRetryAt}
        WHERE id = #{id} AND status = 'PROCESSING' AND deleted = 0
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
     * {@link #claimForProcessing(Long, Integer)} 的 {@code ON UPDATE CURRENT_TIMESTAMP}
     * 写成 DB 时钟, 这里拿 DB 自己的 {@code NOW()} 减阈值去比 ⇒ 同源,
     * 不受应用机时钟漂移影响。
     *
     * <p><b>回收 = 记一次失败</b>: 行卡在 PROCESSING 说明进程崩在「认领成功」与
     * 「记账完成」之间 ⇒ 这一行<b>确实失败过一次</b> ⇒ {@code retry_count + 1}。
     * <ul>
     *   <li>{@code retry_count + 1 >= max_retries} ⇒ 直接进 {@code DEAD_LETTER}
     *       (不再重投, 否则毒事件 —— 每次消费都把进程打死 —— 会无限重投、
     *       永远到不了死信);</li>
     *   <li>否则退回 {@code PENDING} 继续重投。</li>
     * </ul>
     *
     * <p><b>⚠ SET 的赋值顺序不能改</b>: {@code status} 必须写在 {@code retry_count}
     * <b>前面</b>。MySQL 单表 UPDATE 的 SET 赋值自左向右生效, 所以 {@code CASE} 里读到的是
     * <b>旧</b> {@code retry_count} (此时还没被改); 即使某个引擎按「全部旧值」求值,
     * 结论也一样 ⇒ 语义确定。调换顺序会让判据变成 off-by-one。
     *
     * <p><b>{@code last_error} 会写一句原因</b>: 由回收器打进 {@code DEAD_LETTER} 的行
     * 不再是「没有原因的死信」。已有的 {@code last_error} 会被<b>保留</b>并用 {@code ' | '}
     * 连接 —— 旧错误通常才是根因。{@code CONCAT(NULL, ' | ')} 返回 NULL ⇒ 外层
     * {@code COALESCE(..., '')} ⇒ {@code last_error} 为空时结果就是干净的一句
     * {@code reclaimed: process died between claim and accounting}。
     *
     * <p><b>这条路径不经 dispatcher 的 1000 字符截断</b>: {@code last_error} 列是
     * {@code TEXT} (MySQL 上限 65535 字节; utf8mb4 下约 16K 字符), 而这里每次只追加
     * 一句固定文本 (约 52 字符) + 一个分隔符、且 {@code max_retries} 默认 3
     * (DefaultEventBus 建行时写死 3) ⇒ 一行最多被回收 3 次 (第 3 次即进 DEAD_LETTER)
     * ⇒ 这里追加的量 ≤ ~165 字符。
     * <p><b>叠加 dispatcher 那边的量</b>: 4.9 round 5 起 {@code markFailed} 也是
     * <b>追加</b>语义, 但它的 SQL 用 {@code LEFT(..., 1000)} 把<b>列值</b>截到
     * ≤1000 字符 ⇒ 这里再追加 ≤ ~165 ⇒ 实际 ≤ ~1.2KB ⇒ 长度有界, 不会膨胀。
     *
     * <p>{@code next_retry_at = #{now}} 是 <b>JVM 时钟</b> (退回 PENDING 后立即可重投)
     * ⇒ 与 {@link #selectPendingBatch} 的比较同源。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = CASE WHEN retry_count + 1 >= max_retries THEN 'DEAD_LETTER' ELSE 'PENDING' END,
            retry_count = retry_count + 1,
            last_error = CONCAT(COALESCE(CONCAT(last_error, ' | '), ''),
                                 'reclaimed: process died between claim and accounting'),
            next_retry_at = #{now}
        WHERE status = 'PROCESSING'
          AND updated_at < DATE_SUB(NOW(), INTERVAL #{timeoutSeconds} SECOND)
          AND deleted = 0
    """)
    int reclaimStaleProcessing(@Param("now") LocalDateTime now,
                                @Param("timeoutSeconds") int timeoutSeconds);
}
