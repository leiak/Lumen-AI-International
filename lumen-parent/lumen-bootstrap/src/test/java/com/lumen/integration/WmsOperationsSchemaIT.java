package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.54 V64 WMS 库内作业 6 表 / 编号 / 状态机 / 权限种子落地验收. */
@DisplayName("WmsOperationsSchema IT (4.54)")
class WmsOperationsSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V64 已应用")
    void migrationApplied() {
        Integer v64 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='64' AND success=1", Integer.class);
        assertThat(v64).isEqualTo(1);
    }

    @Test
    @DisplayName("6 张库内作业表列集精确落地")
    void tableColumns() {
        assertCols("wms_move_order", "id,tenant_id,move_no,warehouse_id,status,reason,remark,"
                + "executed_at,cancelled_at,created_at,updated_at,deleted,version");
        assertCols("wms_move_line", "id,tenant_id,move_id,line_no,item_id,from_location_id,to_location_id,qty,"
                + "created_at,updated_at,deleted,version");
        assertCols("wms_stock_count", "id,tenant_id,count_no,warehouse_id,scope_location_id,scope_item_id,status,"
                + "remark,started_at,submitted_at,adjusted_at,closed_at,cancelled_at,created_at,updated_at,deleted,version");
        assertCols("wms_stock_count_line", "id,tenant_id,count_id,line_no,location_id,item_id,book_qty,"
                + "actual_qty,diff_qty,remark,created_at,updated_at,deleted,version");
        assertCols("wms_pick_wave", "id,tenant_id,wave_no,warehouse_id,status,task_count,remark,"
                + "started_at,completed_at,cancelled_at,created_at,updated_at,deleted,version");
        assertCols("wms_pick_task", "id,tenant_id,wave_id,outbound_note_id,outbound_line_id,warehouse_id,"
                + "location_id,item_id,qty,picked_qty,status,picked_at,seq_no,created_at,updated_at,deleted,version");
    }

    @Test
    @DisplayName("唯一键与查询索引精确落地")
    void uniqueKeysAndIndexes() {
        assertUk("wms_move_order", "uk_wms_move_no", "tenant_id,move_no");
        assertUk("wms_move_line", "uk_wms_move_line", "move_id,line_no");
        assertUk("wms_stock_count", "uk_wms_count_no", "tenant_id,count_no");
        assertUk("wms_stock_count_line", "uk_wms_count_line", "count_id,line_no");
        assertUk("wms_stock_count_line", "uk_wms_count_line_sku", "count_id,location_id,item_id");
        assertUk("wms_pick_wave", "uk_wms_wave_no", "tenant_id,wave_no");
        assertUk("wms_pick_task", "uk_wms_task_line", "tenant_id,wave_id,outbound_line_id");

        assertKey("wms_move_order", "idx_wms_move_status", "tenant_id,warehouse_id,status");
        assertKey("wms_stock_count", "idx_wms_count_status", "tenant_id,warehouse_id,status");
        assertKey("wms_pick_wave", "idx_wms_wave_status", "tenant_id,warehouse_id,status");
        assertKey("wms_pick_task", "idx_wms_task_note", "tenant_id,outbound_note_id");
        assertKey("wms_pick_task", "idx_wms_task_wave", "wave_id,status");
    }

    @Test
    @DisplayName("CHECK 约束按表落地")
    void checkConstraints() {
        assertChecks("wms_move_order", "chk_wms_move_status");
        assertChecks("wms_move_line", "chk_wms_move_loc_diff,chk_wms_move_qty");
        assertChecks("wms_stock_count", "chk_wms_count_status");
        assertChecks("wms_stock_count_line", "chk_wms_count_actual_qty,chk_wms_count_book_qty");
        assertChecks("wms_pick_wave", "chk_wms_wave_status");
        assertChecks("wms_pick_task", "chk_wms_task_picked,chk_wms_task_qty,chk_wms_task_status");
    }

    @Test
    @DisplayName("编号规则 id=22/23/24 已 seed")
    void numberRulesSeeded() {
        String rules = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(id,':',code,':',prefix,':',date_format,':',seq_length,':',reset_policy) "
                        + "ORDER BY id SEPARATOR '|') FROM sys_number_rule WHERE id BETWEEN 22 AND 24",
                String.class);
        assertThat(rules).isEqualTo("22:WMS_WAVE:WV:yyyyMMdd:4:DAY|"
                + "23:WMS_MOVE:MV:yyyyMMdd:4:DAY|"
                + "24:WMS_COUNT:SC:yyyyMMdd:4:DAY");
    }

    @Test
    @DisplayName("WMS_PICK_WAVE / WMS_MOVE / WMS_STOCK_COUNT 共 11 条转换就位且 tenant_id=0")
    void stateMachinesSeeded() {
        String wave = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='WMS_PICK_WAVE' AND deleted=0",
                String.class);
        assertThat(wave).isEqualTo("PENDING>PICKING@role:wms_clerk,PICKING>COMPLETED@role:wms_clerk,"
                + "PENDING>CANCELLED@role:wms_clerk");

        String move = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='WMS_MOVE' AND deleted=0",
                String.class);
        assertThat(move).isEqualTo("DRAFT>DONE@role:wms_clerk,DRAFT>CANCELLED@role:wms_clerk");

        String count = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='WMS_STOCK_COUNT' AND deleted=0",
                String.class);
        assertThat(count).isEqualTo("COUNTING>SUBMITTED@role:wms_clerk,DRAFT>COUNTING@role:wms_clerk,"
                + "SUBMITTED>ADJUSTED@role:wms_manager,SUBMITTED>CLOSED@role:wms_manager,"
                + "DRAFT>CANCELLED@role:wms_clerk,COUNTING>CANCELLED@role:wms_clerk");

        Integer badTenant = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code IN "
                        + "('WMS_PICK_WAVE','WMS_MOVE','WMS_STOCK_COUNT') AND tenant_id <> 0", Integer.class);
        assertThat(badTenant).as("状态机 seed 必须是全局行 tenant_id=0").isZero();

        Integer badGuard = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code IN "
                        + "('WMS_PICK_WAVE','WMS_MOVE','WMS_STOCK_COUNT') AND deleted=0 "
                        + "AND (guard_expression IS NULL OR NOT EXISTS "
                        + "  (SELECT 1 FROM sys_role r WHERE r.deleted=0 "
                        + "     AND CONCAT('role:', LOWER(r.code)) = guard_expression))",
                Integer.class);
        assertThat(badGuard).as("guard_expression 引用的角色必须真实存在").isZero();
    }

    @Test
    @DisplayName("权限 305..321 共 17 个与绑定 634..690 共 57 行精确就位")
    void permissionsAndBindings() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 305 AND 321",
                String.class);
        assertThat(perms).isEqualTo("wms:wave:list,wms:wave:create,wms:wave:pick,wms:wave:cancel,"
                + "wms:move:list,wms:move:create,wms:move:update,wms:move:execute,wms:move:cancel,"
                + "wms:count:list,wms:count:create,wms:count:update,wms:count:start,wms:count:submit,"
                + "wms:count:adjust,wms:count:close,wms:count:cancel");

        Integer permCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission WHERE id BETWEEN 305 AND 321 AND parent_id IS NULL "
                        + "AND type='API' AND status=1", Integer.class);
        assertThat(permCount).isEqualTo(17);

        Integer bindCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE id BETWEEN 634 AND 690", Integer.class);
        assertThat(bindCount).isEqualTo(57);

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 634 AND 690", String.class);
        assertThat(bindings).isEqualTo(rep("1", 305, 321) + "," + rep("2", 305, 321) + ","
                + rep("3", 305, 318) + ",3-321,"
                + "4-305,4-308,4-309,4-313,4-314,4-319,4-320,4-321");
    }

    @Test
    @DisplayName("角色矩阵计数：角色 1/2 各 17、3 为 15、4 为 8")
    void roleMatrixCounts() {
        Integer r1 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=1 AND permission_id BETWEEN 305 AND 321",
                Integer.class);
        Integer r2 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=2 AND permission_id BETWEEN 305 AND 321",
                Integer.class);
        Integer r3 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=3 AND permission_id BETWEEN 305 AND 321",
                Integer.class);
        Integer r4 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=4 AND permission_id BETWEEN 305 AND 321",
                Integer.class);
        assertThat(r1).isEqualTo(17);
        assertThat(r2).isEqualTo(17);
        assertThat(r3).isEqualTo(15);
        assertThat(r4).isEqualTo(8);
    }

    private static String rep(String role, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int p = from; p <= to; p++) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(role).append('-').append(p);
        }
        return sb.toString();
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
