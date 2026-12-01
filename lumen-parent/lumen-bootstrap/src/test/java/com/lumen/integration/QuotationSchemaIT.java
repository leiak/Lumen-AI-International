package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.13 Task 1 —— 询价报价域的库表/种子落地验收.
 *
 * <p>Flyway 会执行 classpath 上所有模块的 {@code V*__*.sql}；本 IT 只验「V46 真的跑过」，
 * 不验 Java 代码 —— 后者由各模块单测覆盖。
 */
@DisplayName("QuotationSchema IT")
class QuotationSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("6 张询价报价表全部存在")
    void allSixTablesExist() {
        for (String table : new String[]{
            "t_inquiry", "t_inquiry_cargo", "t_quotation", "t_quotation_item",
            "t_base_rate", "t_surcharge"}) {
            Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                Integer.class, table);
            assertThat(n).as("表 %s 应存在", table).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("t_order 补上 source_type / source_id 两个来源列")
    void orderHasSourceColumns() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order' "
                + "AND COLUMN_NAME IN ('source_type','source_id')",
            Integer.class);
        assertThat(n).isEqualTo(2);
    }

    @Test
    @DisplayName("编号规则 INQ / QT 已 seed")
    void numberRulesSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_number_rule WHERE code IN ('INQ','QT')",
            Integer.class);
        assertThat(n).isEqualTo(2);
    }

    @Test
    @DisplayName("INQUIRY / QUOTATION 状态机 seed 覆盖设计中的转换")
    void stateMachinesSeeded() {
        Integer inquiry = jdbc.queryForObject(
            "SELECT COUNT(*) FROM t_state_transition "
                + "WHERE state_machine_code='INQUIRY' AND tenant_id=0 AND deleted=0",
            Integer.class);
        Integer quotation = jdbc.queryForObject(
            "SELECT COUNT(*) FROM t_state_transition "
                + "WHERE state_machine_code='QUOTATION' AND tenant_id=0 AND deleted=0",
            Integer.class);
        assertThat(inquiry).as("INQUIRY 转换条数").isGreaterThanOrEqualTo(9);
        assertThat(quotation).as("QUOTATION 转换条数").isGreaterThanOrEqualTo(12);
    }

    @Test
    @DisplayName("报价管理端权限已 seed")
    void permissionsSeeded() {
        Integer n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sys_permission "
                + "WHERE code IN ('inquiry:view','quotation:view','customer:quotation:accept')",
            Integer.class);
        assertThat(n).isEqualTo(3);
    }
}
