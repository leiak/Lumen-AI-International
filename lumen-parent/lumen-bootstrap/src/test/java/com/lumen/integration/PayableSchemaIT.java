package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.43 Task 1 — 供应商应付域 V57 + WMS 采购来源 V58 库表/种子落地验收.
 */
@DisplayName("PayableSchema IT (4.43)")
class PayableSchemaIT extends IntegrationBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("V57/V58 已应用：flyway_schema_history 有 success 记录")
    void migrationsApplied() {
        Integer v57 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='57' AND success=1",
                Integer.class);
        Integer v58 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='58' AND success=1",
                Integer.class);
        assertThat(v57).as("V57 供应商应付域迁移").isEqualTo(1);
        assertThat(v58).as("V58 WMS 入库单采购来源迁移").isEqualTo(1);
    }

    @Test
    @DisplayName("t_payable 列集与唯一键 uk_payable_no/uk_payable_po 落地")
    void payableTableShape() {
        Integer table = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_payable'",
                Integer.class);
        assertThat(table).isEqualTo(1);

        String columns = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_payable'",
                String.class);
        assertThat(columns).isEqualTo("id,tenant_id,payable_no,po_id,supplier_id,amount,currency_code,"
                + "status,approved_at,paid_at,cancel_reason,remark,created_at,updated_at,deleted,version");

        String ukNo = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME='t_payable' "
                        + "AND INDEX_NAME='uk_payable_no' AND NON_UNIQUE=0",
                String.class);
        String ukPo = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME='t_payable' "
                        + "AND INDEX_NAME='uk_payable_po' AND NON_UNIQUE=0",
                String.class);
        assertThat(ukNo).isEqualTo("tenant_id,payable_no");
        assertThat(ukPo).isEqualTo("tenant_id,po_id");
    }

    @Test
    @DisplayName("wms_inbound_note.source_po_id 列与 uk_wms_inbound_source_po 唯一键落地")
    void wmsInboundSourcePoColumn() {
        Integer col = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME='wms_inbound_note' "
                        + "AND COLUMN_NAME='source_po_id' AND IS_NULLABLE='YES'",
                Integer.class);
        assertThat(col).isEqualTo(1);

        String uk = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME='wms_inbound_note' "
                        + "AND INDEX_NAME='uk_wms_inbound_source_po' AND NON_UNIQUE=0",
                String.class);
        assertThat(uk).isEqualTo("tenant_id,source_po_id");
    }

    @Test
    @DisplayName("SUPPLIER_PAYABLE 状态机 4 条（tenant_id=0）且 guard 角色真实存在")
    void stateMachineSeeded() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='SUPPLIER_PAYABLE' AND tenant_id=0 AND deleted=0",
                Integer.class);
        assertThat(n).isEqualTo(5);

        String transitions = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',transition_name) "
                        + "ORDER BY sort_order SEPARATOR ',') FROM t_state_transition "
                        + "WHERE state_machine_code='SUPPLIER_PAYABLE' AND tenant_id=0 AND deleted=0",
                String.class);
        assertThat(transitions).isEqualTo(
                "OPEN>APPROVED@approve,OPEN>CANCELLED@cancel,APPROVED>PAID@pay,APPROVED>CANCELLED@cancel,PAID>REVERSED@reverse");

        Integer guards = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition t "
                        + "WHERE t.state_machine_code='SUPPLIER_PAYABLE' AND t.tenant_id=0 "
                        + "AND NOT EXISTS (SELECT 1 FROM sys_role r WHERE r.code = SUBSTRING_INDEX(t.guard_expression, ':', -1))",
                Integer.class);
        assertThat(guards).as("guard_expression 的 role:* 必须能在 sys_role 找到").isZero();
    }

    @Test
    @DisplayName("权限 292/293 + 6 条绑定 + AP 编号规则已 seed")
    void permissionsNumberingSeeded() {
        String codes = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission "
                        + "WHERE id IN (292,293) AND deleted=0",
                String.class);
        assertThat(codes).isEqualTo("finance:payable:view,finance:payable:manage");

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY role_id,permission_id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE permission_id BETWEEN 292 AND 293",
                String.class);
        assertThat(bindings).isEqualTo("1-292,1-293,11-292,11-293,13-292,13-293");

        Integer rule = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE id=18 AND code='AP' AND prefix='AP'",
                Integer.class);
        assertThat(rule).isEqualTo(1);
    }
}
