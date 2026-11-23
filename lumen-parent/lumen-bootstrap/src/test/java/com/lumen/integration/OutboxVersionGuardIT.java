package com.lumen.integration;

import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxProperties;
import com.lumen.extension.outbox.OutboxStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 outbox 的<b>版本闸</b>（4.9 round 6）—— 跑<b>真 MySQL</b>，验<b>真 SQL</b>。
 *
 * <p><b>为什么不能用单测代替</b>: {@code markDone} / {@code markFailed} 的版本闸
 * 写在 SQL 的 {@code WHERE version = #{claimVersion} + 1} 里 ⇒ mock mapper 的单测
 * 只能证明「Java 侧传了什么参数」, 证明不了 SQL 对不对。而这一条闸的全部价值
 * 恰恰在 SQL 里 ⇒ 必须真跑一次。
 *
 * <p><b>测什么</b>:
 * <ol>
 *   <li>认领成功后, 用<b>认领时的快照版本</b>记账 ⇒ 成功（闸放行）;</li>
 *   <li>版本被推进过之后, 用<b>旧的快照版本</b>记账 ⇒ 失败（闸拦住）;</li>
 *   <li>回收器回收后（<b>真跑</b> {@code reclaimStaleProcessing}）, 旧快照记账 ⇒ 失败。</li>
 *   <li>回收 → 被别人重新认领 ⇒ 迟到的那次记账<b>只被版本闸</b>挡住（status 闸放行）;</li>
 * </ol>
 *
 * <p><b>⚠ 回收器的 WHERE 没有行级过滤</b> ⇒ 它会回收表里<b>所有</b>满足判龄条件的
 * PROCESSING 行 ⇒ 理论上会波及别的 IT 留在共享表里的行。
 * ⇒ 这里用<b>很大的判龄阈值</b>（{@code timeoutSeconds = 3600}, 即 1 小时）来把范围收窄到
 * <b>自己这一行</b>: 本行的 {@code updated_at} 被推到 2 小时前（满足判龄）, 而别的 IT
 * 留下的行是几分钟前 ⇒ <b>不满足 1 小时的判龄</b> ⇒ 不会被碰到。
 * <p><b>⚠ 已知残留风险</b>（4.9 门禁 2 修复后的诚实版本）: <b>后台回收器默认不跑</b>
 * （基类 {@link IntegrationBase} 把 {@code lumen.outbox.enabled} 关了）⇒ 表里
 * <b>可能</b>留着上一次运行残留的 PROCESSING 行（reuse 容器模式尤其可能）⇒
 * 本用例调用的那条回收 SQL（<b>生产 SQL</b>，<b>没有行级过滤</b>）
 * <b>可能连它一起回收</b> ⇒ 保留为已知残留风险，<b>不为此改生产 SQL</b>。
 * <p><b>实测影响范围有限</b>（但不是「只可能」）:
 * <ul>
 *   <li>全仓库<b>只有本 IT</b> 会**显式**把行写成 PROCESSING;</li>
 *   <li>⚠ 而<b>后台 dispatcher</b>（只在 {@code CsEscalationIT} /
 *       {@code OrderBillingAccrualIT} 两个上下文里开着）也会把行推进 PROCESSING
 *       ⇒ 容器恰在消费窗口被杀时, <b>别的 IT 插的行</b>也会以 PROCESSING 残留
 *       （仓库里有 <b>至少 14 个</b> IT 涉及 outbox
 *       （口径: 全仓 {@code --include=*IT.java}
 *       搜 {@code eventBus.publish|EventBus|t_event_outbox} 命中 14 个;
 *       若按「提到 outbox」宽口径搜则是 21 个）,
 *       其中绝大多数会往 {@code t_event_outbox} 插行）⇒
 *       那些行<b>不带 {@code vg-} 前缀</b> ⇒ 本类的 {@code @AfterEach} <b>删不掉</b>;</li>
 *   <li>能被本类 {@code @AfterEach} 清掉的, 只有本 IT 自己插的那些（带 {@code vg-} 前缀）。</li>
 * </ul>
 *
 * <p><b>⚠ 把 next_retry_at 放到 +1 小时</b>: 插行时就把 {@code next_retry_at}
 * 放到 +1 小时 ⇒ 保证这一行<b>只被本用例自己</b>的调用碰到
 * （手工 {@code dispatch()} 也不会碰它 —— 候选查询是
 * {@code next_retry_at <= now}）。
 *
 * <p><b>⚠ 清理自己插入的行</b>: 本类的 {@code @AfterEach} 会把 {@code vg-} 前缀的行删掉;
 * 若进程被杀导致没删干净, 那些行会一直停在 PROCESSING（<b>后台回收器默认关着</b>）,
 * 下一次运行（本类或 reuse 模式）可能被回收 SQL 波及 ⇒ 已知残留风险。
 */
class OutboxVersionGuardIT extends IntegrationBase {

    @Autowired EventOutboxMapper outboxMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired OutboxProperties outboxProperties;

    @Test
    void markDone_acceptsTheClaimSnapshotVersion() {
        long id = insertPendingRow();

        // 认领: 快照版本 0 ⇒ 成功后 DB 侧 version = 1
        assertThat(outboxMapper.claimForProcessing(id, 0)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(1);

        // 记账: 传**认领时的快照**（0）⇒ SQL 判据 `version = 0 + 1` ⇒ 命中
        assertThat(outboxMapper.markDone(id, 0, LocalDateTime.now())).isEqualTo(1);
        assertThat(statusOf(id)).isEqualTo(OutboxStatus.DONE.name());
    }

    @Test
    void markFailed_rejectsAStaleSnapshotVersion() {
        long id = insertPendingRow();

        assertThat(outboxMapper.claimForProcessing(id, 0)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(1);

        // 模拟「版本被推进」（例如回收器回收, 或被别人重新认领）
        jdbcTemplate.update("UPDATE t_event_outbox SET version = version + 1 WHERE id = ?", id);
        assertThat(currentVersion(id)).isEqualTo(2);

        // 旧的快照版本（0）⇒ 判据 `version = 0 + 1` = 1 ≠ 2 ⇒ 必须被挡住
        assertThat(outboxMapper.markFailed(id, 0, OutboxStatus.PENDING.name(), 1,
                "boom", LocalDateTime.now())).isZero();
        // 行不能被这次失败的记账改掉
        assertThat(statusOf(id)).isEqualTo(OutboxStatus.PROCESSING.name());
        // 一个列都不能被改（MySQL 单条 UPDATE 原子 ⇒ 0 行 ⇒ 完全没写）
        assertThat(retryCountOf(id)).isEqualTo(0);
        assertThat(lastErrorOf(id)).isNull();
    }

    /**
     * <b>真跑</b>回收器 —— 验生产 SQL 里那条 {@code version = version + 1}。
     *
     * <p>⚠ {@code max_retries = 1} ⇒ 回收时 {@code retry_count + 1 >= max_retries}
     * ⇒ 这一行直接进 {@code DEAD_LETTER} ⇒ <b>任何 dispatcher 都不会再选中它</b>
     * （DEAD_LETTER 不在候选查询的 {@code status = 'PENDING'} 里）⇒ 不会与本用例抢行。
     */
    @Test
    void reclaim_bumpsTheVersion() {
        long id = insertPendingRow(1);
        assertThat(outboxMapper.claimForProcessing(id, 0)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(1);

        // 把本行的 updated_at 推到 2 小时前 ⇒ 只有本行满足「判龄 1 小时」的回收条件。
        // ⚠ updated_at 有 ON UPDATE CURRENT_TIMESTAMP —— 这里**显式赋值** ⇒ 显式值生效。
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET updated_at = DATE_SUB(NOW(), INTERVAL 2 HOUR) WHERE id = ?", id);

        // ⚠ 这条是**生产的**回收 SQL —— 它没有行级过滤, 靠上面那个「很大的阈值」把范围收窄。
        outboxMapper.reclaimStaleProcessing(LocalDateTime.now(), 3600);

        // 回收推了 version（1 → 2）
        assertThat(currentVersion(id)).isEqualTo(2);
        assertThat(statusOf(id)).isEqualTo(OutboxStatus.DEAD_LETTER.name());
        assertThat(retryCountOf(id)).isEqualTo(1);
        // ⚠ 这一行的 status 现在是 DEAD_LETTER ⇒ 记账 SQL 里那道 status 闸
        //   （WHERE status = 'PROCESSING'）**已经**会挡住它 ⇒ 这条断言
        //   **不能单独**证明「版本闸在挡」（4.9 round 8 订正）。
        //   ⇒ 「挡住它的只可能是版本闸」的那条证明在下面第 4 个用例
        //   staleSnapshot_isRejected_afterReclaimAndReclaim（那里 status 仍是 PROCESSING）。
        assertThat(outboxMapper.markFailed(id, 0, OutboxStatus.PENDING.name(), 1,
                "boom", LocalDateTime.now())).isZero();
    }

    /**
     * 迟到的那次记账**只被版本闸挡住**（不是被 status 闸挡住）。
     *
     * <p>时序: A 认领（快照 0 ⇒ version 1）→ 回收器把行退回 PENDING 并推进世代
     * （version 2）→ B 用快照 2 重新认领（version 3）⇒ A 的那次迟到记账
     * （判据 {@code version = 0 + 1} = 1）此刻面对的是 version 3 ⇒ 不匹配 ⇒ 被拒。
     * <p><b>为什么这条能证明「是版本闸在挡」</b>: 此刻这一行的 status 是 {@code PROCESSING}
     * （B 刚认领）⇒ status 闸<b>放行</b> ⇒ 唯一能挡住 A 的就是版本闸。
     */
    @Test
    void staleSnapshot_isRejected_afterReclaimAndReclaim() {
        long id = insertPendingRow();
        // A 认领: 快照 0 ⇒ DB version = 1
        assertThat(outboxMapper.claimForProcessing(id, 0)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(1);

        // 模拟「回收器回收」: 退回 PENDING + 世代推进（1 → 2）+ 记一次失败（retry_count → 1）。
        // ⚠ 这里用 JdbcTemplate 而不是真跑 reclaimStaleProcessing:
        //   ① 生产的回收语句**没有行级过滤** ⇒ 它会把表里其它 IT 残留的、判龄已过的
        //      PROCESSING 行一起回收（已知残留风险, 见类 javadoc）;
        //   ② 它还会把 last_error 追加一段文案（本用例不关心）。
        //   这里只借用它的「世代推进 + 退回 PENDING」语义, 并把
        //   next_retry_at 推到未来 ⇒ 这一行不会被任何候选查询（next_retry_at <= now）选中。
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET status = 'PENDING', version = version + 1, "
                + "retry_count = retry_count + 1, next_retry_at = DATE_ADD(NOW(), INTERVAL 1 HOUR) "
                + "WHERE id = ? AND status = 'PROCESSING'", id);
        assertThat(currentVersion(id)).isEqualTo(2);

        // B 重新认领: 快照 2 ⇒ DB version = 3
        assertThat(outboxMapper.claimForProcessing(id, 2)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(3);

        // A 的迟到记账（快照 0）⇒ 判据 `version = 0 + 1` = 1 ≠ 3 ⇒ 被挡住
        // ⚠ 此刻 status = PROCESSING ⇒ status 闸放行 ⇒ 挡住它的**只可能是版本闸**
        assertThat(statusOf(id)).isEqualTo(OutboxStatus.PROCESSING.name());
        assertThat(outboxMapper.markFailed(id, 0, OutboxStatus.PENDING.name(), 1,
                "boom", LocalDateTime.now())).isZero();
        // 一个列都不能被改
        assertThat(statusOf(id)).isEqualTo(OutboxStatus.PROCESSING.name());
        assertThat(currentVersion(id)).isEqualTo(3);
        assertThat(retryCountOf(id)).isEqualTo(1);
        assertThat(lastErrorOf(id)).isNull();

        // B 的那次记账（快照 2）⇒ 判据 `version = 2 + 1` = 3 ⇒ 命中
        assertThat(outboxMapper.markFailed(id, 2, OutboxStatus.PENDING.name(), 2,
                "boom", LocalDateTime.now().plusHours(1))).isEqualTo(1);
        assertThat(retryCountOf(id)).isEqualTo(2);
    }

    /**
     * 自证断言: 基类上下文里后台 poller <b>确实没在跑</b>。
     *
     * <p>基类 {@link IntegrationBase} 统一设 {@code lumen.outbox.enabled=false}
     * ⇒ 所有 IT 上下文默认都没有后台派发。
     */
    @Test
    void backgroundPoller_isOff_inTheBaseContext() {
        assertThat(outboxProperties.isEnabled())
                .as("基类 IntegrationBase 统一 lumen.outbox.enabled=false ⇒ 所有 IT 上下文默认没有后台 poller")
                .isFalse();
    }

    /**
     * 后台 poller 确实没在跑 —— 4.9 门禁 2 的修复把开关下沉到 {@link IntegrationBase}，
     * 全仓 IT 默认关掉后台派发 ⇒ 一行「已到期」的 PENDING 行放 3 秒（&gt; 轮询周期 2s）
     * 也不会被自动认领。
     *
     * <p>这条是整套 IT 确定性的地基：如果哪天有人把基类上的
     * {@code lumen.outbox.enabled=false} 删了，别的 IT 的「恰好投递 1 次」断言
     * 就会重新变回假红（别的上下文的 poller 会抢行）。所以这里把它钉成一条断言。
     */
    @Test
    void backgroundPoller_isOff_soADuePendingRowIsNotClaimedInBackground() throws Exception {
        long id = insertPendingRow(3);
        // 让这一行**立刻到期** ⇒ 如果后台 poller 在跑，它会在 2s 内认领它。
        jdbcTemplate.update("UPDATE t_event_outbox SET next_retry_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", id);

        Thread.sleep(3_000);

        EventOutbox row = outboxMapper.selectById(id);
        assertThat(row).as("刚插入的 PENDING 行必须还在（没被删）").isNotNull();
        assertThat(row.getStatus())
                .as("后台 poller 必须没在跑（基类统一 lumen.outbox.enabled=false）—— 否则会抢本 IT 的行")
                .isEqualTo(OutboxStatus.PENDING.name());
        assertThat(currentVersion(id)).as("没被认领 ⇒ version 没被推进").isEqualTo(0);
    }

    // ---------------------------------------------------------------- helpers

    /** 插一行 PENDING 的 outbox（version = 0, max_retries = 3）并返回它的 id。 */
    private long insertPendingRow() {
        return insertPendingRow(3);
    }

    /** 插一行 PENDING 的 outbox（version = 0）并返回它的 id。 */
    private long insertPendingRow(int maxRetries) {
        EventOutbox row = new EventOutbox();
        // ⚠ event_id 列是 VARCHAR(36) ⇒ UUID 不加前缀（加了会超长报错）。
        row.setEventId(UUID.randomUUID().toString());
        row.setEventType("country.state_changed");
        row.setAggregateType("SysCountry");
        // ⚠ aggregate_id 用随机值 ⇒ 不与别的 IT 的过滤条件撞上。
        row.setAggregateId("vg-" + UUID.randomUUID());
        row.setTenantId(1L);
        row.setPayload("{\"eventId\":\"x\",\"tenantId\":1,\"countryId\":1}");
        row.setStatus(OutboxStatus.PENDING.name());
        row.setRetryCount(0);
        row.setMaxRetries(maxRetries);
        // 推到未来 ⇒ 这一行只会被本用例自己的调用碰到（候选查询是 next_retry_at <= now）。
        row.setNextRetryAt(LocalDateTime.now().plusHours(1));
        outboxMapper.insert(row);
        return row.getId();
    }

    private Integer currentVersion(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT version FROM t_event_outbox WHERE id = ?", Integer.class, id);
    }

    private String statusOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM t_event_outbox WHERE id = ?", String.class, id);
    }

    private Integer retryCountOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT retry_count FROM t_event_outbox WHERE id = ?", Integer.class, id);
    }

    private String lastErrorOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT last_error FROM t_event_outbox WHERE id = ?", String.class, id);
    }

    /**
     * 删掉本 IT 插的行 —— 不留在共享表里。
     *
     * <p>本类的 {@code @AfterEach} 会把 {@code vg-} 前缀的行删掉;
     * 若进程被杀导致没删干净, 那些行会一直停在 PROCESSING（<b>后台回收器默认关着</b>）,
     * 下一次运行（本类或 reuse 模式）可能被回收 SQL 波及 ⇒ 已知残留风险。
     */
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM t_event_outbox WHERE aggregate_type = 'SysCountry' "
                + "AND aggregate_id LIKE 'vg-%'");
    }
}
