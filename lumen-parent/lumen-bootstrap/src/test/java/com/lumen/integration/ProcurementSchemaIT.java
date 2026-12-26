package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 迭代 4.20 Task 1 —— 采购供应域库表/种子落地验收. */
@DisplayName("ProcurementSchema IT")
class ProcurementSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("6 张采购供应表全部存在")
    void allTablesExist() {
        for (String table : new String[]{
                "t_purchase_supplier", "t_purchase_contract",
                "t_purchase_request", "t_purchase_request_item",
                "t_purchase_order", "t_purchase_order_item"}) {
            Integer n = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                    Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 SUP/PC/PR/PO 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE code IN ('SUP','PC','PR','PO')",
                Integer.class);
        assertThat(n).isEqualTo(4);
    }

    @Test
    @DisplayName("PURCHASE_REQUEST/ORDER/CONTRACT 状态机 seed 已落地")
    void stateMachineSeeded() {
        Integer pr = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='PURCHASE_REQUEST' AND tenant_id=0 AND deleted=0",
                Integer.class);
        Integer po = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='PURCHASE_ORDER' AND tenant_id=0 AND deleted=0",
                Integer.class);
        Integer pc = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='PURCHASE_CONTRACT' AND tenant_id=0 AND deleted=0",
                Integer.class);
        assertThat(pr).as("PURCHASE_REQUEST 转换数").isGreaterThanOrEqualTo(4);
        assertThat(po).as("PURCHASE_ORDER 转换数").isGreaterThanOrEqualTo(9);
        assertThat(pc).as("PURCHASE_CONTRACT 转换数").isGreaterThanOrEqualTo(4);
    }

    @Test
    @DisplayName("13 个采购权限与角色 18 已 seed（4.50/4.51/4.52 各增 2 个）")
    void permissionsSeeded() {
        Integer perms = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission WHERE code LIKE 'purchase:%'", Integer.class);
        Integer role = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role WHERE id=18 AND code='purchase_officer'", Integer.class);
        assertThat(perms).isEqualTo(13);
        assertThat(role).isEqualTo(1);
    }

    @Test
    @DisplayName("采购角色绑定 18 条已落地")
    void roleBindingsSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE permission_id BETWEEN 283 AND 289",
                Integer.class);
        assertThat(n).isEqualTo(18);
    }
}
