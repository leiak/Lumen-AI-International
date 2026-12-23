package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.50 V61 质量扣款单库表/种子落地验收. */
@DisplayName("QualityClaimSchema IT (4.50)")
class QualityClaimSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V61 已应用")
    void migrationApplied() {
        Integer v61 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='61' AND success=1", Integer.class);
        assertThat(v61).isEqualTo(1);
    }

    @Test
    @DisplayName("t_quality_claim 列集与两个唯一键落地")
    void tableShape() {
        String columns = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_quality_claim'", String.class);
        assertThat(columns).isEqualTo("id,tenant_id,claim_no,po_id,supplier_id,payable_id,sku,item_name,"
                + "quality_status,claim_qty,unit_price,penalty_rate,claim_amount,currency_code,reason,status,"
                + "reject_reason,submitted_at,approved_at,settled_at,created_at,updated_at,deleted,version");

        for (String uk : new String[]{"uk_claim_no", "uk_claim_po_sku"}) {
            String cols = jdbc.queryForObject(
                    "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                            + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                            + "AND TABLE_NAME='t_quality_claim' AND INDEX_NAME=? AND NON_UNIQUE=0",
                    String.class, uk);
            assertThat(cols).as(uk).isEqualTo("uk_claim_no".equals(uk) ? "tenant_id,claim_no" : "tenant_id,po_id,sku");
        }
    }

    @Test
    @DisplayName("QCL 编号规则 + QUALITY_CLAIM 5 条状态机 + 权限 299/300 与绑定就位")
    void seeds() {
        Integer rule = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_number_rule WHERE id=20 AND code='QCL' AND prefix='QCL'", Integer.class);
        assertThat(rule).isEqualTo(1);

        String transitions = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',transition_name) ORDER BY sort_order SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='QUALITY_CLAIM'", String.class);
        assertThat(transitions).isEqualTo("DRAFT>SUBMITTED@submit,SUBMITTED>APPROVED@approve,"
                + "SUBMITTED>REJECTED@reject,APPROVED>SETTLED@settle,APPROVED>REJECTED@reject");

        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 299 AND 300",
                String.class);
        assertThat(perms).isEqualTo("purchase:quality_claim:view,purchase:quality_claim:manage");

        String binds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 622 AND 625", String.class);
        assertThat(binds).isEqualTo("1-299,1-300,18-299,18-300");
    }
}
