package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.56 V66 分润与成本分摊 5 表 / 编号 / 状态机 / 权限种子落地验收. */
@DisplayName("Profit Schema IT (4.56)")
class ProfitSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V66 已应用")
    void migrationApplied() {
        Integer v66 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='66' AND success=1", Integer.class);
        assertThat(v66).isEqualTo(1);
    }

    @Test
    @DisplayName("5 张分润分摊表列集精确落地")
    void tableColumns() {
        assertCols("t_order_cost_item", "id,tenant_id,cost_no,order_id,segment_id,cost_type,amount,"
                + "currency_code,exchange_rate,base_amount,remark,created_at,updated_at,deleted,version");
        assertCols("t_profit_share_rule", "id,tenant_id,rule_name,partner_type,partner_id,share_rate,"
                + "status,remark,created_at,updated_at,deleted,version");
        assertCols("t_order_profit_snapshot", "id,tenant_id,snapshot_no,order_id,snapshot_version,basis,"
                + "status,revenue_amount,cost_amount,gross_profit,gross_margin_pct,share_total,currency_code,"
                + "fx_rate,basis_detail,fail_reason,computed_at,remark,created_at,updated_at,deleted,version");
        assertCols("t_profit_allocation_item", "id,tenant_id,snapshot_id,segment_id,segment_no_label,"
                + "segment_mode,basis_value,ratio,revenue_allocated,direct_cost,shared_cost,cost_allocated,"
                + "gross_profit,created_at,updated_at,deleted,version");
        assertCols("t_profit_share_item", "id,tenant_id,snapshot_id,rule_id,partner_type,partner_id,"
                + "share_base,share_rate,share_amount,created_at,updated_at,deleted,version");
    }

    @Test
    @DisplayName("唯一键与查询索引精确落地")
    void uniqueKeysAndIndexes() {
        assertUk("t_order_cost_item", "uk_cost_item_no", "tenant_id,cost_no");
        assertKey("t_order_cost_item", "idx_cost_item_order", "tenant_id,order_id");
        assertKey("t_profit_share_rule", "idx_profit_rule_partner",
                "tenant_id,partner_type,partner_id,status");
        assertUk("t_order_profit_snapshot", "uk_profit_snapshot_no", "tenant_id,snapshot_no");
        assertUk("t_order_profit_snapshot", "uk_profit_snapshot_version",
                "tenant_id,order_id,snapshot_version");
        assertKey("t_order_profit_snapshot", "idx_profit_snapshot_status", "tenant_id,status");
        assertUk("t_profit_allocation_item", "uk_profit_alloc_segment", "snapshot_id,segment_id");
        assertUk("t_profit_share_item", "uk_profit_share_rule", "snapshot_id,rule_id");
    }

    @Test
    @DisplayName("CHECK 约束按表落地")
    void checkConstraints() {
        assertChecks("t_order_cost_item", "chk_cost_item_amount,chk_cost_item_base,"
                + "chk_cost_item_rate,chk_cost_item_type");
        assertChecks("t_profit_share_rule", "chk_profit_rule_partner_type,chk_profit_rule_rate,"
                + "chk_profit_rule_status");
        assertChecks("t_order_profit_snapshot", "chk_profit_snapshot_amounts,chk_profit_snapshot_basis,"
                + "chk_profit_snapshot_profit,chk_profit_snapshot_share,chk_profit_snapshot_status");
        assertChecks("t_profit_allocation_item", "chk_profit_alloc_amounts,chk_profit_alloc_basis,"
                + "chk_profit_alloc_cost,chk_profit_alloc_gross,chk_profit_alloc_ratio");
        assertChecks("t_profit_share_item", "chk_profit_share_amount,chk_profit_share_base,"
                + "chk_profit_share_rate");
    }

    @Test
    @DisplayName("编号规则 id=26/27 已 seed")
    void numberRulesSeeded() {
        String r26 = jdbc.queryForObject(
                "SELECT CONCAT(id,':',code,':',prefix,':',date_format,':',seq_length,':',reset_policy) "
                        + "FROM sys_number_rule WHERE id=26", String.class);
        assertThat(r26).isEqualTo("26:PROFIT_SNAPSHOT:PFT:yyyyMMdd:4:DAY");
        String r27 = jdbc.queryForObject(
                "SELECT CONCAT(id,':',code,':',prefix,':',date_format,':',seq_length,':',reset_policy) "
                        + "FROM sys_number_rule WHERE id=27", String.class);
        assertThat(r27).isEqualTo("27:COST_ITEM:CST:yyyyMMdd:4:DAY");
    }

    @Test
    @DisplayName("PROFIT_SNAPSHOT 3 条转换就位且 tenant_id=0，守卫角色存在")
    void stateMachineSeeded() {
        String machine = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='PROFIT_SNAPSHOT' AND deleted=0",
                String.class);
        assertThat(machine).isEqualTo("PENDING>RUNNING@role:finance_manager,"
                + "RUNNING>COMPLETED@role:finance_manager,"
                + "RUNNING>FAILED@role:finance_manager");

        Integer badTenant = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code='PROFIT_SNAPSHOT' AND tenant_id <> 0",
                Integer.class);
        assertThat(badTenant).as("状态机 seed 必须是全局行 tenant_id=0").isZero();

        Integer badGuard = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code='PROFIT_SNAPSHOT' AND deleted=0 "
                        + "AND (guard_expression IS NULL OR NOT EXISTS "
                        + "  (SELECT 1 FROM sys_role r WHERE r.deleted=0 "
                        + "     AND CONCAT('role:', LOWER(r.code)) = guard_expression))",
                Integer.class);
        assertThat(badGuard).as("guard_expression 引用的角色必须真实存在").isZero();
    }

    @Test
    @DisplayName("权限 327..335 共 9 个与绑定 707..740 共 34 行精确就位")
    void permissionsAndBindings() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 327 AND 335",
                String.class);
        assertThat(perms).isEqualTo("profit:cost:list,profit:cost:create,profit:rule:list,"
                + "profit:rule:create,profit:rule:disable,profit:snapshot:list,profit:snapshot:view,"
                + "profit:snapshot:create,profit:snapshot:compute");

        Integer permCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission WHERE id BETWEEN 327 AND 335 AND parent_id IS NULL "
                        + "AND type='API' AND status=1", Integer.class);
        assertThat(permCount).isEqualTo(9);

        String paths = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(id,':',path) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_permission WHERE id BETWEEN 327 AND 335", String.class);
        assertThat(paths).isEqualTo("327:/profit/cost-items,328:/profit/cost-items,"
                + "329:/profit/share-rules,330:/profit/share-rules,331:/profit/share-rules,"
                + "332:/profit/snapshots,333:/profit/snapshots,334:/profit/snapshots,335:/profit/snapshots");

        Integer bindCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE id BETWEEN 707 AND 740", Integer.class);
        assertThat(bindCount).isEqualTo(34);

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 707 AND 740", String.class);
        assertThat(bindings).isEqualTo("1-327,1-328,1-329,1-330,1-331,1-332,1-333,1-334,1-335,"
                + "13-327,13-328,13-329,13-330,13-331,13-332,13-333,13-334,13-335,"
                + "11-327,11-328,11-329,11-332,11-333,11-334,11-335,"
                + "12-327,12-329,12-332,12-333,"
                + "16-327,16-328,"
                + "17-327,17-332,17-333");
    }

    @Test
    @DisplayName("角色矩阵计数：角色 1/13 各 9、11 为 7、12 为 4、16 为 2、17 为 3")
    void roleMatrixCounts() {
        Integer r1 = count(1);
        Integer r13 = count(13);
        Integer r11 = count(11);
        Integer r12 = count(12);
        Integer r16 = count(16);
        Integer r17 = count(17);
        assertThat(r1).isEqualTo(9);
        assertThat(r13).isEqualTo(9);
        assertThat(r11).isEqualTo(7);
        assertThat(r12).isEqualTo(4);
        assertThat(r16).isEqualTo(2);
        assertThat(r17).isEqualTo(3);
    }

    private Integer count(int roleId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=? AND permission_id BETWEEN 327 AND 335",
                Integer.class, roleId);
    }

    private void assertCols(String table, String expectedCsv) {
        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?",
                String.class, table);
        assertThat(cols).as(table + " 列集").isEqualTo(expectedCsv);
    }

    private void assertUk(String table, String index, String expectedCols) {
        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME=? AND INDEX_NAME=? AND NON_UNIQUE=0",
                String.class, table, index);
        assertThat(cols).as(table + "." + index + " 唯一键").isEqualTo(expectedCols);
    }

    private void assertKey(String table, String index, String expectedCols) {
        Integer nonUnique = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT NON_UNIQUE) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=? AND NON_UNIQUE=1",
                Integer.class, table, index);
        assertThat(nonUnique).as(table + "." + index + " 应为普通索引").isEqualTo(1);
        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=?",
                String.class, table, index);
        assertThat(cols).as(table + "." + index + " 索引列").isEqualTo(expectedCols);
    }

    private void assertChecks(String table, String expectedCsv) {
        String checks = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONSTRAINT_NAME ORDER BY CONSTRAINT_NAME SEPARATOR ',') "
                        + "FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME=? AND CONSTRAINT_TYPE='CHECK'",
                String.class, table);
        assertThat(checks).as(table + " CHECK 约束").isEqualTo(expectedCsv);
    }
}
