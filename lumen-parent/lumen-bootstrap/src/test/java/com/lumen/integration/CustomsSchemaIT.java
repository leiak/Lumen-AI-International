package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 迭代 4.16 Task 1 —— 报关与关务域库表/种子落地验收. */
@DisplayName("CustomsSchema IT")
class CustomsSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("6 张报关关务表全部存在")
    void allSixTablesExist() {
        for (String table : new String[]{
            "t_customs_declaration", "t_customs_declaration_item", "t_customs_document",
            "t_hs_code", "t_country_region", "t_customer_address"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 DEC 已 seed")
    void numberRuleSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_number_rule WHERE code='DEC'", Integer.class);
        assertThat(n).isEqualTo(1);
    }

    @Test
    @DisplayName("CUSTOMS 状态机 seed 已落地")
    void stateMachineSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM t_state_transition "
                + "WHERE state_machine_code='CUSTOMS' AND tenant_id=0 AND deleted=0",
            Integer.class);
        assertThat(n).isGreaterThanOrEqualTo(14);
    }

    @Test
    @DisplayName("4.41：redraft 与 inspect_exception 两条转移已由 V50 seed（无需新迁移）")
    void actionTransitionsSeeded() {
        List<String> names = jdbc.queryForList(
                "SELECT CONCAT(from_state, '>', to_state, '@', transition_name) "
                    + "FROM t_state_transition "
                    + "WHERE state_machine_code='CUSTOMS' AND tenant_id=0 AND deleted=0 "
                    + "AND transition_name IN ('redraft','inspect_exception')",
                String.class);
        assertThat(names).containsExactlyInAnyOrder(
                "RETURNED>DRAFT@redraft",
                "INSPECTING>INSPECTION_EXCEPTION@inspect_exception");
    }

    @Test
    @DisplayName("报关管理端与门户权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_permission "
                + "WHERE code IN ('customs:create','customs:release','customer:customs:view')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
