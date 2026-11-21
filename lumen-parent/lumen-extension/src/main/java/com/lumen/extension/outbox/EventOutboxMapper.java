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
 * <p><b>{@code version} 列 = 「世代计数器」</b>（4.9 round 6 订正）:
 * <b>认领</b>（{@code SET version = version + 1}）与<b>回收</b>
 * （{@code reclaimStaleProcessing} 里的 {@code version = version + 1}）<b>两条都会推它</b>
 * ⇒ 任何一次「这一行换人处理」都会把世代推进 ⇒ 手里握着旧世代快照的 dispatcher
 * 既认领不到、也记不了账。
 * <p><b>⚠ 范围限定</b>: 上面说的是「<b>这 5 条语句</b>里」的情形。
 * {@code EventOutboxMapper extends BaseMapper<EventOutbox>} ⇒ 仓库里注册了
 * {@code OptimisticLockerInnerInterceptor} ⇒ <b>MP 实体更新路径</b>（{@code updateById} 等）
 * 同样会推 {@code version}。生产代码目前<b>没有</b>这条路径（写侧只有
 * {@code DefaultEventBus.insert}）⇒ 「<b>除认领与回收之外，没有别的路径推 version</b>」
 * 在<b>生产</b>上成立;
 * 但 IT 里用 {@code updateById} 会推版本（现有 {@code OutboxConcurrencyIT} /
 * {@code OutboxRetryIT} 就在用）。
 * <p><b>认领闸</b>: {@code WHERE ... AND version = #{version}}（快照）⇒ 认领成功时
 * DB 侧 version 变成「快照 + 1」。
 * <p><b>记账闸</b>（4.9 round 6 新增）: {@code markDone} / {@code markFailed} 的
 * {@code WHERE ... AND version = #{claimVersion} + 1} ⇒ <b>只有本次认领的那一次能记账</b>。
 * <p><b>⚠ 「没有机会写回」这句话只对<em>认领路径</em>成立</b>: 认领路径上, 手里握着
 * 陈旧快照的 dispatcher 会被版本闸挡掉 ⇒ 它那份陈旧的 {@code retry_count} 快照确实
 * 没机会写回。<b>但记账路径在 round 6 之前是没有闸的</b> ⇒ 迟到的那次记账会用陈旧
 * 快照覆盖新的一次（见 {@link #markDone} 的时序说明）—— 这是 4.9 round 6 修掉的残留竞态。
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
     * <p><b>与记账闸的配合 (4.9 round 6)</b>: 认领成功 ⇒ DB 侧 version = 快照 + 1 ⇒
     * 记账时 {@code markDone} / {@code markFailed} 的
     * {@code AND version = #{claimVersion} + 1} 恰好匹配 ⇒ 正常路径记账成功。
     * <p>而<b>迟到的</b>那次记账会被挡掉 —— 判据是「<b>各自认领时的快照</b>」:
     * 假设 A 用快照 V 认领（DB 侧 V+1）、后来 B 用快照 V'（V' &gt; V）重新认领
     * （DB 侧 V'+1）⇒ A 的记账判据是 {@code version = V + 1}，而 DB 侧现在是 V'+1
     * ⇒ <b>不匹配</b> ⇒ A 的记账被拒（0 行）⇒ 不会覆盖 B 的记账。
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
     * <p><b>⚠ 版本闸 (4.9 round 6)</b>: WHERE 里还有
     * {@code AND version = #{claimVersion} + 1} —— {@code claimVersion} 是
     * <b>本次认领时用的快照版本</b>（认领那句 {@code SET version = version + 1}
     * 把 DB 侧 version 推成了「快照 + 1」）⇒ 只有<b>本次认领的那一次</b>能记账。
     * <p><b>为什么必须有它</b>: 只靠 {@code status='PROCESSING'} 挡不住
     * 「回收器退回 PENDING → 别的 dispatcher 重新认领（status 又变回 PROCESSING）」
     * 这条路 ⇒ 迟到的那次记账会用<b>陈旧快照覆盖新的一次</b>（retry_count 被退还、
     * 状态被改回 PENDING、下一轮能再认领一次 ⇒ 同一事件被并发消费三次）。
     * <p><b>为什么「+1」写在 SQL 里而不是调用点</b>: 认领是 {@code version = version + 1}、
     * 记账是 {@code version = #{claimVersion} + 1} —— 两个「+1」在<b>同一条链路上</b>;
     * 若把算术放到 Java 调用点, 少传/多传 1 ⇒ <b>每一次记账都 0 行</b> ⇒ 所有行卡在
     * PROCESSING ⇒ 回收器批量打死信 ⇒ <b>全量丢事件</b>。放进 SQL ⇒ 调用点无算术 ⇒ 不可能错。
     *
     * <p>{@code AND deleted = 0} ⇒ 软删 (逻辑删除) 的行不会被标 DONE。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = 'DONE', processed_at = #{processedAt}
        WHERE id = #{id} AND status = 'PROCESSING' AND deleted = 0
          AND version = #{claimVersion} + 1
    """)
    int markDone(@Param("id") Long id,
                 @Param("claimVersion") Integer claimVersion,
                 @Param("processedAt") LocalDateTime processedAt);

    /**
     * ③-失败: 记一次失败。
     *
     * <p>{@code status} 由调用方决定: {@code PENDING} (还能重试) 或
     * {@code DEAD_LETTER} (达到 max_retries)。
     *
     * <p><b>⚠ 版本闸 (4.9 round 6)</b>: {@code AND version = #{claimVersion} + 1} ——
     * 理由与 {@link #markDone} 完全相同（详见那里的时序说明）:
     * {@code status='PROCESSING'} 单独<b>挡不住</b>「回收器退回 PENDING → 被重新认领」
     * 这条路 ⇒ 迟到的那次失败会用陈旧快照覆盖新的一次。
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
     * <p><b>长度上界</b>: 外层 {@code LEFT(..., 1000)} ⇒ <b>经本语句写入后, 列值 ≤ 1000 字符</b>
     * （回收器那条路径没有 LEFT, 每次回收追加 52 + 3 = 55 字符、<b>最多回收 max_retries 次</b>
     *   ⇒ 追加 ≤ 55 × max_retries 字符 ⇒ 全局上界 <b>~1000 + 55 × max_retries 字符</b>
     *   —— 默认 {@code max_retries = 3} ⇒ <b>~1165 字符</b>）
     * ⇒ 不会撑爆 {@code TEXT} (MySQL 上限 65535 <b>字节</b>) ——
     * <b>前提</b>: utf8mb4 下 {@code (1000 + 55 × max_retries) × 4 ≤ 65535}
     * ⇒ {@code max_retries ≤ 279}。{@code max_retries} 是每行可配、无 CHECK 约束的列
     * ⇒ 理论上可以配到更大; 生产写侧 {@code DefaultEventBus} 写死 3
     * ⇒ 实际 ~1165 字符 / 最坏 ~4.7KB ⇒ 安全。
     * <p><b>⚠ 单位</b>: 上面是<b>字符</b>口径; 字节口径最坏 ~4.7KB（utf8mb4 4 字节/字符）。
     * MySQL 的 {@code LEFT(str, 1000)} 按<b>字符</b>计数 ⇒ 1000 字符最坏 4000 字节 < 65535 ⇒ 安全。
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
          AND version = #{claimVersion} + 1
    """)
    int markFailed(@Param("id") Long id,
                   @Param("claimVersion") Integer claimVersion,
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
     * 「记账完成」之间 ⇒ 这一行<b>记一次失败</b>（<b>未必是真失败</b> —— 任务体可能
     * 压根没跑过）⇒ {@code retry_count + 1}。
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
     * 一句固定文本 (52 字符) + 一个分隔符 (3 字符) = <b>55 字符</b>。
     * <p><b>⚠ 「一行最多被回收几次」取决于那一行的 {@code max_retries} 列</b>
     * （V7 的默认值是 3; 生产写侧 {@code DefaultEventBus} 建行时写死 3,
     *  但<b>这一列是每行可配的</b> ⇒ 上界应写成 <b>max_retries 次</b>,
     *  不是「3 次」—— 只有那行的 max_retries 恰好是 3 时才是 3 次）
     * ⇒ 这里追加的量 ≤ <b>55 × max_retries</b> 字符。
     * <p><b>叠加 dispatcher 那边的量</b>: 4.9 round 5 起 {@code markFailed} 也是
     * <b>追加</b>语义, 但它的 SQL 用 {@code LEFT(..., 1000)} 把<b>列值</b>截到
     * ≤1000 字符 ⇒ 这里再追加 ≤ 55 × max_retries ⇒ 实际 ≤ <b>~1000 + 55 × max_retries 字符</b>
     * （默认 max_retries = 3 ⇒ ~1165 字符; utf8mb4 最坏 ~4.7KB）⇒ 长度有界, 不会膨胀。
     *
     * <p>{@code next_retry_at = #{now}} 是 <b>JVM 时钟</b> (退回 PENDING 后立即可重投)
     * ⇒ 与 {@link #selectPendingBatch} 的比较同源。
     *
     * <p><b>⚠ 回收也推 version (4.9 round 6)</b>: SET 里的 {@code version = version + 1}
     * ⇒ 回收是一次「<b>这一行换人处理</b>」⇒ 世代推进 ⇒ 手里握着<b>回收前</b>那个世代快照的
     * dispatcher 既认领不到、也记不了账 ⇒ 它那次迟到的记账不会覆盖重新认领后的那一次。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
        UPDATE t_event_outbox
        SET status = CASE WHEN retry_count + 1 >= max_retries THEN 'DEAD_LETTER' ELSE 'PENDING' END,
            retry_count = retry_count + 1,
            version = version + 1,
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
