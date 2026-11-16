package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.7 — IT 的 JDBC 连接 collation 必须与建表 collation 一致。
 *
 * <p>背景: 4.6 的 PortalFreightOrderIT teardown 用 CAST(...) 表达式与列比较,
 * 在真实 MySQL 8 上报 1267 Illegal mix of collations —— 症状被 runQuietly 吞掉 → 假绿。
 * 4.6 修的是症状 (清理语句改参数化), 根因是连接 collation 与建表 collation 不同。
 *
 * <p>本 IT 把连接 collation 钉死 —— 将来有人把 connectionCollation 参数删掉,
 * 这里立刻红, 而不是等某个清理语句炸 1267 时才发现 (而且可能又被吞掉)。
 */
class ConnectionCollationIT extends IntegrationBase {

    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("连接 collation 是 utf8mb4_unicode_ci —— 与建表 collation 一致")
    void connectionCollationMatchesSchemaCollation() {
        String collation = jdbc.queryForObject(
                "SELECT @@collation_connection", String.class);
        assertThat(collation)
                .as("IT 的连接 collation 必须与建表 collation (utf8mb4_unicode_ci) 一致, "
                        + "否则「列 vs 表达式」比较报 1267")
                .isEqualTo("utf8mb4_unicode_ci");
    }
}
