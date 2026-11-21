package com.lumen.integration;

import com.lumen.extension.outbox.EventOutbox;
import com.lumen.extension.outbox.EventOutboxMapper;
import com.lumen.extension.outbox.OutboxStatus;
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
 *   <li>回收器回收后, 旧快照记账 ⇒ 失败。</li>
 * </ol>
 *
 * <p><b>⚠ 不用回收器做「版本推进」</b>: 回收器的 WHERE 没有行级过滤 ⇒
 * 会把<b>别的 IT</b> 留在表里的 PROCESSING 行一起回收 ⇒ 污染共享的 outbox 表。
 * ⇒ 这里用 {@link JdbcTemplate} 精确地只推<b>自己这一行</b>的 version。
 *
 * <p><b>⚠ 把 next_retry_at 推到未来</b>: 后台 {@code @Scheduled} poller 与 IT 共享
 * 同一张表 ⇒ 若本行的 next_retry_at 已经到期, poller 可能抢先认领它
 * （⇒ version 被推高 ⇒ 本用例的断言变成假红）。⇒ 插行时就把 next_retry_at
 * 放到 +1 小时, 让 poller 看不见它。
 */
class OutboxVersionGuardIT extends IntegrationBase {

    @Autowired EventOutboxMapper outboxMapper;
    @Autowired JdbcTemplate jdbcTemplate;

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
    }

    @Test
    void reclaim_bumpsTheVersion() {
        long id = insertPendingRow();
        assertThat(outboxMapper.claimForProcessing(id, 0)).isEqualTo(1);
        assertThat(currentVersion(id)).isEqualTo(1);

        // 只回收**自己这一行**（不用 mapper 的批量回收 —— 那会波及别的 IT 的行）
        // ⚠ next_retry_at 也推到未来 ⇒ 后台 poller 不会把这行当成到期候选。
        jdbcTemplate.update(
                "UPDATE t_event_outbox SET status = 'PENDING', version = version + 1, "
                + "retry_count = retry_count + 1, next_retry_at = DATE_ADD(NOW(), INTERVAL 1 HOUR) "
                + "WHERE id = ? AND status = 'PROCESSING'", id);

        assertThat(currentVersion(id)).isEqualTo(2);
        // 旧快照记账被挡住
        assertThat(outboxMapper.markFailed(id, 0, OutboxStatus.PENDING.name(), 1,
                "boom", LocalDateTime.now())).isZero();
    }

    // ---------------------------------------------------------------- helpers

    /** 插一行 PENDING 的 outbox（version = 0）并返回它的 id。 */
    private long insertPendingRow() {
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
        row.setMaxRetries(3);
        // 推到未来 ⇒ 后台 poller 不会与本用例抢这一行。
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
}
