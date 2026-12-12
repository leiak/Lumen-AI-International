package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 迭代 4.17 Task 1 —— 多式联运段域库表/种子落地验收. */
@DisplayName("SegmentSchema IT")
class SegmentSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("2 张段表全部存在")
    void allTablesExist() {
        for (String table : new String[]{"t_order_segment", "t_segment_handover"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("编号规则 SEG 已 seed")
    void numberRuleSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_number_rule WHERE code='SEG'", Integer.class);
        assertThat(n).isEqualTo(1);
    }

    @Test
    @DisplayName("SEGMENT 状态机 seed 已落地")
    void stateMachineSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM t_state_transition "
                + "WHERE state_machine_code='SEGMENT' AND tenant_id=0 AND deleted=0",
            Integer.class);
        assertThat(n).isGreaterThanOrEqualTo(10);
    }

    @Test
    @DisplayName("段管理端与门户权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_permission "
                + "WHERE code IN ('segment:create','segment:handover','customer:segment:view')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
