package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.52 V63 询比价 5 表/编号/状态机/权限种子落地验收. */
@DisplayName("RfqSchema IT (4.52)")
class RfqSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V63 已应用")
    void migrationApplied() {
        Integer v63 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='63' AND success=1", Integer.class);
        assertThat(v63).isEqualTo(1);
    }

    @Test
    @DisplayName("5 张询比价表列集与唯一键落地")
    void tableShape() {
        String rfqCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_rfq'",
                String.class);
        assertThat(rfqCols).isEqualTo("id,tenant_id,rfq_no,title,pr_id,currency_code,current_round,deadline,"
                + "rfq_status,awarded_quote_id,awarded_supplier_id,awarded_amount,po_id,cancel_reason,remark,"
                + "created_at,updated_at,deleted,version");

        String itemCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_rfq_item'",
                String.class);
        assertThat(itemCols).isEqualTo("id,tenant_id,rfq_id,sku,item_name,qty,uom,"
                + "created_at,updated_at,deleted,version");

        String supplierCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_rfq_supplier'",
                String.class);
        assertThat(supplierCols).isEqualTo("id,tenant_id,rfq_id,supplier_id,created_at,updated_at,deleted,version");

        String quoteCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_rfq_quote'",
                String.class);
        assertThat(quoteCols).isEqualTo("id,tenant_id,rfq_id,round_no,supplier_id,total_amount,currency_code,"
                + "lead_days,valid_until,quote_status,revision,remark,submitted_at,"
                + "created_at,updated_at,deleted,version");

        String quoteItemCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_rfq_quote_item'",
                String.class);
        assertThat(quoteItemCols).isEqualTo("id,tenant_id,quote_id,sku,item_name,qty,unit_price,amount,uom,"
                + "created_at,updated_at,deleted,version");

        assertUk("t_rfq", "uk_rfq_no", "tenant_id,rfq_no");
        assertUk("t_rfq_item", "uk_rfq_item_sku", "tenant_id,rfq_id,sku");
        assertUk("t_rfq_supplier", "uk_rfq_supplier", "tenant_id,rfq_id,supplier_id");
        assertUk("t_rfq_quote", "uk_rfq_quote", "tenant_id,rfq_id,round_no,supplier_id");
        assertUk("t_rfq_quote_item", "uk_rfq_quote_item", "tenant_id,quote_id,sku");
    }

    @Test
    @DisplayName("RFQ 编号规则 id=21 已 seed")
    void numberRuleSeeded() {
        String code = jdbc.queryForObject(
                "SELECT CONCAT(code,':',prefix,':',reset_policy) FROM sys_number_rule WHERE id=21", String.class);
        assertThat(code).isEqualTo("RFQ:RFQ:DAY");
    }

    @Test
    @DisplayName("RFQ 7 条 + RFQ_QUOTE 3 条状态机转换就位")
    void stateMachinesSeeded() {
        String rfq = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',transition_name) ORDER BY sort_order SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='RFQ' AND tenant_id=0 AND deleted=0",
                String.class);
        assertThat(rfq).isEqualTo("DRAFT>OPEN@open,OPEN>CLOSED@closeRound,CLOSED>OPEN@nextRound,"
                + "CLOSED>AWARDED@award,DRAFT>CANCELLED@cancel,OPEN>CANCELLED@cancel,CLOSED>CANCELLED@cancel");

        String quote = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',transition_name) ORDER BY sort_order SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='RFQ_QUOTE' AND tenant_id=0 AND deleted=0",
                String.class);
        assertThat(quote).isEqualTo("SUBMITTED>WITHDRAWN@withdraw,SUBMITTED>AWARDED@award,"
                + "SUBMITTED>NOT_AWARDED@notAward");
    }

    @Test
    @DisplayName("权限 303/304 与绑定 630..633 就位")
    void permissionsAndBindings() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 303 AND 304",
                String.class);
        assertThat(perms).isEqualTo("purchase:rfq:view,purchase:rfq:manage");

        String binds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 630 AND 633", String.class);
        assertThat(binds).isEqualTo("1-303,1-304,18-303,18-304");
    }

    private void assertUk(String table, String index, String expectedCols) {
        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME=? AND INDEX_NAME=? AND NON_UNIQUE=0",
                String.class, table, index);
        assertThat(cols).as(table + "." + index).isEqualTo(expectedCols);
    }
}
