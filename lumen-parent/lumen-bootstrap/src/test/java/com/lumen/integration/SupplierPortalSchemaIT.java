package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.48 V60 供应商门户库表/种子落地验收. */
@DisplayName("SupplierPortalSchema IT (4.48)")
class SupplierPortalSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V60 已应用")
    void migrationApplied() {
        Integer v60 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='60' AND success=1", Integer.class);
        assertThat(v60).isEqualTo(1);
    }

    @Test
    @DisplayName("t_supplier_user_link 列集与唯一键落地")
    void linkTableShape() {
        String columns = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_supplier_user_link'", String.class);
        assertThat(columns).isEqualTo("id,tenant_id,user_id,supplier_id,is_primary,created_at,updated_at,deleted,version");

        String uk = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_supplier_user_link' AND INDEX_NAME='uk_link_user_supplier' AND NON_UNIQUE=0",
                String.class);
        assertThat(uk).isEqualTo("tenant_id,user_id,supplier_id,deleted");
    }

    @Test
    @DisplayName("supplier 角色 + 3 权限 + 3 绑定就位")
    void roleAndPermissions() {
        Integer role = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role WHERE id=19 AND code='supplier' AND deleted=0", Integer.class);
        assertThat(role).isEqualTo(1);

        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission "
                        + "WHERE id BETWEEN 296 AND 298", String.class);
        assertThat(perms).isEqualTo("supplier:contract:view,supplier:order:view,supplier:payable:view");

        String binds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY permission_id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE role_id=19", String.class);
        assertThat(binds).isEqualTo("19-296,19-297,19-298");
    }
}
