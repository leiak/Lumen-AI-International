package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.46 — V59 应付冲销/红冲迁移落地验收。 */
@DisplayName("PayableReversalSchema IT (4.46)")
class PayableReversalSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("V59 已应用")
    void migrationApplied() {
        Integer v = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='59' AND success=1",
                Integer.class);
        assertThat(v).isEqualTo(1);
    }

    @Test
    @DisplayName("t_payable_reversal 列集与唯一键落地")
    void tableShape() {
        String columns = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_payable_reversal'",
                String.class);
        assertThat(columns).isEqualTo("id,tenant_id,reversal_no,source_payable_id,direction,"
                + "amount,currency_code,reason,operator_id,created_at,updated_at,deleted,version");

        String uk = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_payable_reversal' "
                        + "AND INDEX_NAME='uk_reversal_no' AND NON_UNIQUE=0",
                String.class);
        assertThat(uk).isEqualTo("tenant_id,reversal_no");
    }

    @Test
    @DisplayName("t_payable 状态 CHECK 已含 REVERSED")
    void payableStatusCheckRelaxed() {
        String check = jdbc.queryForObject(
                "SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS "
                        + "WHERE CONSTRAINT_SCHEMA=DATABASE() AND CONSTRAINT_NAME='chk_payable_status'",
                String.class);
        assertThat(check).contains("REVERSED");
    }

    @Test
    @DisplayName("权限 294/295 + 4 条绑定 + PRV 编号规则已 seed")
    void permissionsNumberingSeeded() {
        String codes = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission "
                        + "WHERE id IN (294,295) AND deleted=0",
                String.class);
        assertThat(codes).isEqualTo("finance:payable:reverse,finance:payable:redflush");

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY role_id,permission_id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE permission_id IN (294,295)",
                String.class);
        assertThat(bindings).isEqualTo("1-294,1-295,13-294,13-295");

        Integer rule = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE id=19 AND code='PRV' AND prefix='PRV'",
                Integer.class);
        assertThat(rule).isEqualTo(1);
    }

    @Test
    @DisplayName("PAID → REVERSED 转移已 seed")
    void reverseTransitionSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code='SUPPLIER_PAYABLE' "
                        + "AND from_state='PAID' AND to_state='REVERSED' AND transition_name='reverse'",
                Integer.class);
        assertThat(n).isEqualTo(1);
    }
}
