package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.15 Task 1 —— 跟踪与异常域库表/种子落地验收.
 *
 * <p>Flyway 会执行 classpath 上所有模块的 {@code V*__*.sql}；本 IT 只验「V49 真的跑过」，
 * 不验 Java 代码 —— 后者由各模块单测覆盖。
 */
@DisplayName("TrackingSchema IT")
class TrackingSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("4 张跟踪异常表全部存在")
    void allFourTablesExist() {
        for (String table : new String[]{
            "t_tracking_event", "t_exception_event", "t_eta", "t_milestone_instance"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 TRK / EXC 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_number_rule WHERE code IN ('TRK','EXC')",
            Integer.class);
        assertThat(n).isEqualTo(2);
    }

    @Test
    @DisplayName("TRACKING / ETA / EXCEPTION 三套状态机 seed 已落地")
    void stateMachinesSeeded() {
        for (String[] pair : new String[][]{
            {"TRACKING", "4"}, {"ETA", "7"}, {"EXCEPTION", "9"}}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                    + "WHERE state_machine_code=? AND tenant_id=0 AND deleted=0",
                Integer.class, pair[0]);
            assertThat(n).as("状态机 %s 的转换条数", pair[0])
                    .isGreaterThanOrEqualTo(Integer.parseInt(pair[1]));
        }
    }

    @Test
    @DisplayName("跟踪异常管理端权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_permission "
                + "WHERE code IN ('tracking:ingest','exception:escalate','eta:confirm')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
