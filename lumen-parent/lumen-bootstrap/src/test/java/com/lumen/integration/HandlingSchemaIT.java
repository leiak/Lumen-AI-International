package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 迭代 4.18 Task 1 —— 装卸/换装转运域库表/种子落地验收. */
@DisplayName("HandlingSchema IT")
class HandlingSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("4 张装卸转运表全部存在")
    void allTablesExist() {
        for (String table : new String[]{
                "t_transshipment_task", "t_handling_order",
                "t_handling_resource", "t_transit_hub"}) {
            Integer n = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                    Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 TSK/HDL 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE code IN ('TSK','HDL')", Integer.class);
        assertThat(n).isEqualTo(2);
    }

    @Test
    @DisplayName("TS/HD 状态机 seed 已落地")
    void stateMachineSeeded() {
        Integer ts = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='TS' AND tenant_id=0 AND deleted=0",
                Integer.class);
        Integer hd = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='HD' AND tenant_id=0 AND deleted=0",
                Integer.class);
        assertThat(ts).as("TS 转换数").isGreaterThanOrEqualTo(7);
        assertThat(hd).as("HD 转换数").isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("转运管理端与门户权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission "
                        + "WHERE code IN ('handling:create','handling:resource','customer:handling:view')",
                Integer.class);
        assertThat(n).isEqualTo(3);
    }

    @Test
    @DisplayName("4.42 V56 枢纽/资源维护权限与 4 条角色绑定已 seed")
    void crudPermissionsSeeded() {
        Integer perms = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission "
                        + "WHERE code IN ('handling:hub:manage','handling:resource:manage')",
                Integer.class);
        assertThat(perms).isEqualTo(2);

        Integer bindings = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE permission_id BETWEEN 290 AND 291",
                Integer.class);
        assertThat(bindings).as("SUPER_ADMIN(1) 与 order_supervisor(17) 各 2 条").isEqualTo(4);
    }
}
