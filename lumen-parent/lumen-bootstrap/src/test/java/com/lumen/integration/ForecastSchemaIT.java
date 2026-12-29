package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.55 V65 需求预测 2 表 / 编号 / 状态机 / 权限种子落地验收. */
@DisplayName("ForecastSchema IT (4.55)")
class ForecastSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V65 已应用")
    void migrationApplied() {
        Integer v65 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='65' AND success=1", Integer.class);
        assertThat(v65).isEqualTo(1);
    }

    @Test
    @DisplayName("2 张预测表列集精确落地")
    void tableColumns() {
        assertCols("t_forecast_run", "id,tenant_id,run_no,forecast_type,dimension_type,dimension_key,"
                + "granularity,lookback_periods,horizon_periods,confidence_pct,alert_threshold,as_of_date,"
                + "status,fail_reason,mape,started_at,completed_at,recalibrated_at,remark,"
                + "created_at,updated_at,deleted,version");
        assertCols("t_forecast_item", "id,tenant_id,run_id,period_index,period_start,period_end,"
                + "forecast_qty,lower_bound,upper_bound,actual_qty,abs_error,alert_flag,"
                + "created_at,updated_at,deleted,version");
    }

    @Test
    @DisplayName("唯一键与查询索引精确落地")
    void uniqueKeysAndIndexes() {
        assertUk("t_forecast_run", "uk_forecast_run_no", "tenant_id,run_no");
        assertUk("t_forecast_item", "uk_forecast_item_period", "run_id,period_index");
        assertKey("t_forecast_run", "idx_forecast_run_status", "tenant_id,status");
    }

    @Test
    @DisplayName("CHECK 约束按表落地")
    void checkConstraints() {
        assertChecks("t_forecast_run", "chk_forecast_run_confidence,chk_forecast_run_dimension,"
                + "chk_forecast_run_granularity,chk_forecast_run_periods,chk_forecast_run_status");
        assertChecks("t_forecast_item", "chk_forecast_item_actuals,chk_forecast_item_error,"
                + "chk_forecast_item_index,chk_forecast_item_interval");
    }

    @Test
    @DisplayName("编号规则 id=25 已 seed")
    void numberRuleSeeded() {
        String rule = jdbc.queryForObject(
                "SELECT CONCAT(id,':',code,':',prefix,':',date_format,':',seq_length,':',reset_policy) "
                        + "FROM sys_number_rule WHERE id=25", String.class);
        assertThat(rule).isEqualTo("25:FORECAST_RUN:FC:yyyyMMdd:4:DAY");
    }

    @Test
    @DisplayName("FORECAST_RUN 4 条转换就位且 tenant_id=0，守卫角色存在")
    void stateMachineSeeded() {
        String machine = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='FORECAST_RUN' AND deleted=0",
                String.class);
        assertThat(machine).isEqualTo("COMPLETED>RECALIBRATED@role:order_supervisor,"
                + "PENDING>RUNNING@role:order_supervisor,"
                + "RUNNING>COMPLETED@role:order_supervisor,"
                + "RUNNING>FAILED@role:order_supervisor");

        Integer badTenant = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code='FORECAST_RUN' AND tenant_id <> 0",
                Integer.class);
        assertThat(badTenant).as("状态机 seed 必须是全局行 tenant_id=0").isZero();

        Integer badGuard = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code='FORECAST_RUN' AND deleted=0 "
                        + "AND (guard_expression IS NULL OR NOT EXISTS "
                        + "  (SELECT 1 FROM sys_role r WHERE r.deleted=0 "
                        + "     AND CONCAT('role:', LOWER(r.code)) = guard_expression))",
                Integer.class);
        assertThat(badGuard).as("guard_expression 引用的角色必须真实存在").isZero();
    }

    @Test
    @DisplayName("权限 322..326 共 5 个与绑定 691..706 共 16 行精确就位")
    void permissionsAndBindings() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 322 AND 326",
                String.class);
        assertThat(perms).isEqualTo("forecast:run:list,forecast:run:view,forecast:run:create,"
                + "forecast:run:execute,forecast:run:recalibrate");

        Integer permCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission WHERE id BETWEEN 322 AND 326 AND parent_id IS NULL "
                        + "AND type='API' AND status=1", Integer.class);
        assertThat(permCount).isEqualTo(5);

        String paths = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(id,':',path) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_permission WHERE id BETWEEN 322 AND 326", String.class);
        assertThat(paths).isEqualTo("322:/forecast/runs,323:/forecast/runs,324:/forecast/runs,"
                + "325:/forecast/runs,326:/forecast/runs");

        Integer bindCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE id BETWEEN 691 AND 706", Integer.class);
        assertThat(bindCount).isEqualTo(16);

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 691 AND 706", String.class);
        assertThat(bindings).isEqualTo("1-322,1-323,1-324,1-325,1-326,"
                + "17-322,17-323,17-324,17-325,17-326,"
                + "16-322,16-323,16-324,16-325,"
                + "15-322,15-323");
    }

    @Test
    @DisplayName("角色矩阵计数：角色 1/17 各 5、16 为 4、15 为 2")
    void roleMatrixCounts() {
        Integer r1 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=1 AND permission_id BETWEEN 322 AND 326",
                Integer.class);
        Integer r15 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=15 AND permission_id BETWEEN 322 AND 326",
                Integer.class);
        Integer r16 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=16 AND permission_id BETWEEN 322 AND 326",
                Integer.class);
        Integer r17 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=17 AND permission_id BETWEEN 322 AND 326",
                Integer.class);
        assertThat(r1).isEqualTo(5);
        assertThat(r17).isEqualTo(5);
        assertThat(r16).isEqualTo(4);
        assertThat(r15).isEqualTo(2);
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
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME=? AND INDEX_NAME=?",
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
