package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.51 V62 合同版本/电子签库表与种子落地验收. */
@DisplayName("ContractVersionSchema IT (4.51)")
class ContractVersionSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V62 已应用")
    void migrationApplied() {
        Integer v62 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='62' AND success=1", Integer.class);
        assertThat(v62).isEqualTo(1);
    }

    @Test
    @DisplayName("t_contract_version / t_contract_signature 列集与唯一键落地")
    void tableShape() {
        String vCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_contract_version'", String.class);
        assertThat(vCols).isEqualTo("id,tenant_id,contract_id,version_no,contract_amount,currency_code,"
                + "valid_from,valid_to,terms,change_reason,status,signing_digest,signed_at,activated_at,"
                + "created_at,updated_at,deleted,version");

        String sCols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_contract_signature'", String.class);
        assertThat(sCols).isEqualTo("id,tenant_id,contract_id,contract_version_id,signer_role,signer_name,"
                + "signature_ref,signed_digest,signed_at,created_at,updated_at,deleted,version");

        String ukVersion = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_contract_version' AND INDEX_NAME='uk_cv_contract_version' AND NON_UNIQUE=0",
                String.class);
        assertThat(ukVersion).isEqualTo("tenant_id,contract_id,version_no");

        String ukSig = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='t_contract_signature' AND INDEX_NAME='uk_cs_version_role' AND NON_UNIQUE=0",
                String.class);
        assertThat(ukSig).isEqualTo("tenant_id,contract_version_id,signer_role");
    }

    @Test
    @DisplayName("CONTRACT_VERSION 7 条状态机 + 权限 301/302 与绑定就位")
    void seeds() {
        String transitions = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',transition_name) ORDER BY sort_order SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='CONTRACT_VERSION'", String.class);
        assertThat(transitions).isEqualTo("DRAFT>SIGNING@submit,SIGNING>SIGNED@sign,SIGNED>ACTIVE@activate,"
                + "ACTIVE>SUPERSEDED@supersede,DRAFT>VOID@void,SIGNING>VOID@void,SIGNED>VOID@void");

        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission WHERE id BETWEEN 301 AND 302",
                String.class);
        assertThat(perms).isEqualTo("purchase:contract_version:view,purchase:contract_version:sign");

        String binds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 626 AND 629", String.class);
        assertThat(binds).isEqualTo("1-301,1-302,18-301,18-302");
    }
}
