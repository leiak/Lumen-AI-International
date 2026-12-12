package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 迭代 4.19 Task 1 —— 逆向物流域库表/种子落地验收. */
@DisplayName("ReverseSchema IT")
class ReverseSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("4 张逆向物流表全部存在")
    void allTablesExist() {
        for (String table : new String[]{
                "t_return_request", "t_return_order",
                "t_return_order_item", "t_return_inspection"}) {
            Integer n = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                    Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 RTN 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE code='RTN'", Integer.class);
        assertThat(n).isEqualTo(1);
    }

    @Test
    @DisplayName("RETURN_REQUEST/RETURN_ORDER 状态机 seed 已落地")
    void stateMachineSeeded() {
        Integer req = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='RETURN_REQUEST' AND tenant_id=0 AND deleted=0",
                Integer.class);
        Integer ord = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='RETURN_ORDER' AND tenant_id=0 AND deleted=0",
                Integer.class);
        assertThat(req).as("RETURN_REQUEST 转换数").isGreaterThanOrEqualTo(10);
        assertThat(ord).as("RETURN_ORDER 转换数").isGreaterThanOrEqualTo(6);
    }

    @Test
    @DisplayName("逆向管理端与门户权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission "
                        + "WHERE code IN ('reverse:request','reverse:approve','customer:reverse:view')",
                Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
