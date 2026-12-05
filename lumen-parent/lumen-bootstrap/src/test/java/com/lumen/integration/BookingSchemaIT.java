package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.14 Task 1 —— 订舱操作域库表/种子落地验收.
 *
 * <p>Flyway 会执行 classpath 上所有模块的 {@code V*__*.sql}；本 IT 只验「V48 真的跑过」，
 * 不验 Java 代码 —— 后者由各模块单测覆盖。
 */
@DisplayName("BookingSchema IT")
class BookingSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("6 张订舱操作表全部存在")
    void allSixTablesExist() {
        for (String table : new String[]{
            "t_booking", "t_booking_cargo", "t_bill_of_lading", "t_bl_cargo",
            "t_shipping_instruction", "t_container"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 BK / BL / SI 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_number_rule WHERE code IN ('BK','BL','SI')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }

    @Test
    @DisplayName("BOOKING / BL / SI / CONTAINER 四套状态机 seed 已落地")
    void stateMachinesSeeded() {
        for (String code : new String[]{"BOOKING", "BL", "SI", "CONTAINER"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                    + "WHERE state_machine_code=? AND tenant_id=0 AND deleted=0",
                Integer.class, code);
            assertThat(n).as("状态机 %s 的转换条数", code).isGreaterThanOrEqualTo(4);
        }
    }

    @Test
    @DisplayName("订舱管理端与门户端权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_permission "
                + "WHERE code IN ('booking:create','bl:release','customer:bl:confirm')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
