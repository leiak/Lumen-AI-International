package com.lumen.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V45 迁移的**字面量**与 Java 常量一致 (Iteration 4.8)。
 *
 * <p><b>为什么要锁这一条</b> —— {@code t_order.created_channel} 的 DDL 里硬写着
 * {@code DEFAULT 'ADMIN'} 与 {@code COMMENT '... ADMIN ... / PORTAL ...'},
 * 而 Java 侧是 {@link OrderConstants#CHANNEL_ADMIN} / {@link OrderConstants#CHANNEL_PORTAL}。
 * 两边**没有任何机制**保证同步: 改一边, 库里就会出现词表外的 {@code created_channel} 值
 * (例如常量改成 {@code ADMIN_PORTAL}、DDL 默认仍是 {@code ADMIN} ⇒ 历史行全是词表外值)。
 * 放行闸 ({@code CHANNEL_PORTAL.equals(...)}) 不会炸 (失败即安全),
 * 但「库里出现词表外的值」这个前提会被悄悄破坏, 且没有任何测试会红。
 *
 * <p>仓库里对这类「DB 常量 ↔ Java 镜像」有现成先例:
 * {@code OrderSchemaIT} 把 {@code t_state_transition} 的 DB 行与
 * {@code OrderConstants.TRANSITIONS} 逐行比对。
 *
 * <p>迁移文件在 {@code lumen-order} 自己的 {@code src/main/resources/db/migration/} 下
 * ⇒ 在本模块的**测试 classpath** 里 (路径 {@code db/migration/}) ⇒ 直接读资源, 不碰数据库。
 *
 * <p><b>断言只作用在「真正的 SQL 语句」上</b> —— runbook 的正文注释里也出现过
 * {@code DEFAULT 'ADMIN'} 与 {@code PORTAL}; 若断言作用在整份文件上, 只改 DDL
 * 而忘了改注释时断言仍会绿 ⇒ 这条测试就白写了。所以先滤掉 {@code --} 注释行。
 */
class OrderCreatedChannelMigrationTest {

    private static final String MIGRATION_RESOURCE = "db/migration/V45__order_created_channel.sql";

    @Test
    @DisplayName("V45 的 DEFAULT 值 = OrderConstants.CHANNEL_ADMIN (只看真正的 DDL 语句, 不看注释)")
    void migrationDefaultValue_matchesChannelAdmin() throws IOException {
        String sql = sqlStatementsOnly(readMigration());

        assertThat(sql)
                .as("V45 的 DEFAULT 值必须等于 CHANNEL_ADMIN —— 否则存量行会落成词表外的值")
                .contains("DEFAULT '" + OrderConstants.CHANNEL_ADMIN + "'");
    }

    @Test
    @DisplayName("V45 的列 COMMENT 里的来源词表 = OrderConstants.CHANNELS (只看真正的 DDL 语句, 不看注释)")
    void migrationComment_coversAllChannels() throws IOException {
        String sql = sqlStatementsOnly(readMigration());

        for (String channel : OrderConstants.CHANNELS) {
            assertThat(sql)
                    .as("V45 的列 COMMENT 里必须出现建单来源 %s —— 词表少一个就是文档与实现脱节", channel)
                    .contains(channel);
        }
    }

    @Test
    @DisplayName("建单来源词表恰好是 ADMIN 与 PORTAL 两个")
    void channels_hasExactlyTwoEntries() {
        assertThat(OrderConstants.CHANNELS)
                .containsExactlyInAnyOrder(OrderConstants.CHANNEL_ADMIN, OrderConstants.CHANNEL_PORTAL);
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION_RESOURCE)) {
            assertThat(in).as("找不到迁移资源 %s", MIGRATION_RESOURCE).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 只留**真正的 SQL 语句** —— 滤掉以 {@code --} 开头的注释行。
     *
     * <p><b>为什么必须滤</b> —— runbook【4】里那行
     * {@code -- ALTER TABLE ... NOT NULL DEFAULT 'ADMIN'} 是**注释**;
     * 若断言作用在整份文件上, 有人只改真正的 DDL 语句而忘了改正文注释时,
     * 断言仍会绿 ⇒ 这条测试就白写了 (它存在的唯一理由就是锁 DDL 漂移)。
     */
    private String sqlStatementsOnly(String migrationText) {
        return migrationText.lines()
                .filter(line -> !line.stripLeading().startsWith("--"))
                .collect(Collectors.joining("\n"));
    }
}
