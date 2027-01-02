package com.lumen.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** 4.57 V67 通知真实渠道 模板改造 / 2 新表 / 编号 / 状态机 / 权限 / 模板种子落地验收. */
@DisplayName("Notification Schema IT (4.57)")
class NotificationSchemaIT extends IntegrationBase {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V67 已应用")
    void migrationApplied() {
        Integer v67 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version='67' AND success=1", Integer.class);
        assertThat(v67).isEqualTo(1);
    }

    @Test
    @DisplayName("notification_template 增 locale 列并改唯一键为 (tenant_id, code, channel, locale)")
    void templateLocaleAndUniqueKey() {
        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION SEPARATOR ',') "
                        + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='notification_template'", String.class);
        assertThat(cols).isEqualTo("id,tenant_id,code,channel,locale,subject,content,vars,"
                + "status,created_at,updated_at,deleted,version");

        assertUk("notification_template", "uk_ntpl_tenant_channel_locale", "tenant_id,code,channel,locale");

        Integer oldUk = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() "
                        + "AND TABLE_NAME='notification_template' AND INDEX_NAME='uk_ntpl_tenant_code'",
                Integer.class);
        assertThat(oldUk).as("旧唯一键 uk_ntpl_tenant_code 应已删除").isZero();

        String welcomeLocale = jdbc.queryForObject(
                "SELECT locale FROM notification_template WHERE id=1 AND code='WELCOME'", String.class);
        assertThat(welcomeLocale).as("既有 WELCOME 模板 locale 默认 zh-CN").isEqualTo("zh-CN");
    }

    @Test
    @DisplayName("两张新表列集精确落地")
    void newTableColumns() {
        assertCols("t_notification_message", "id,tenant_id,message_no,template_code,channel,locale,"
                + "receiver_user_id,receiver_customer_id,receiver_addr,biz_type,biz_id,event_key,"
                + "subject,content,payload_json,dedup_key,status,retry_count,max_retry,next_retry_at,"
                + "last_error,sent_at,read_at,created_at,updated_at,deleted,version");
        assertCols("t_notification_unsubscribe", "id,tenant_id,channel,receiver_addr,reason,"
                + "created_at,updated_at");
    }

    @Test
    @DisplayName("唯一键/索引/CHECK 约束按表落地")
    void keysIndexesAndChecks() {
        assertUk("t_notification_message", "uk_notif_msg_no", "tenant_id,message_no");
        assertKey("t_notification_message", "idx_notif_msg_receiver",
                "tenant_id,channel,receiver_user_id,read_at");
        assertKey("t_notification_message", "idx_notif_msg_status",
                "tenant_id,status,next_retry_at");
        assertKey("t_notification_message", "idx_notif_msg_dedup",
                "tenant_id,dedup_key,created_at");
        assertUk("t_notification_unsubscribe", "uk_notif_unsub", "tenant_id,channel,receiver_addr");

        assertChecks("t_notification_message",
                "chk_notif_msg_channel,chk_notif_msg_retry,chk_notif_msg_status");
        assertChecks("t_notification_unsubscribe", "chk_notif_unsub_channel");
    }

    @Test
    @DisplayName("编号 28 NOTIFICATION_MESSAGE 已 seed")
    void numberRuleSeeded() {
        String r28 = jdbc.queryForObject(
                "SELECT CONCAT(id,':',code,':',prefix,':',date_format,':',seq_length,':',reset_policy) "
                        + "FROM sys_number_rule WHERE id=28", String.class);
        assertThat(r28).isEqualTo("28:NOTIFICATION_MESSAGE:NTF:yyyyMMdd:4:DAY");
    }

    @Test
    @DisplayName("NOTIFICATION_MESSAGE 6 条转换就位且 tenant_id=0，guard=system")
    void stateMachineSeeded() {
        String machine = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state,'>',to_state,'@',guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code='NOTIFICATION_MESSAGE' AND deleted=0",
                String.class);
        assertThat(machine).isEqualTo("PENDING>SENDING@system,"
                + "PENDING>SKIPPED@system,"
                + "SENDING>SENT@system,"
                + "SENDING>RETRYING@system,"
                + "RETRYING>SENDING@system,"
                + "RETRYING>DEAD@system");

        Integer badTenant = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition "
                        + "WHERE state_machine_code='NOTIFICATION_MESSAGE' AND tenant_id <> 0",
                Integer.class);
        assertThat(badTenant).as("状态机 seed 必须是全局行 tenant_id=0").isZero();
    }

    @Test
    @DisplayName("权限 336..340 共 5 个与绑定 741..759 共 19 行精确就位")
    void permissionsAndBindings() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') "
                        + "FROM sys_permission WHERE id BETWEEN 336 AND 340", String.class);
        assertThat(perms).isEqualTo("notification:message:list,notification:message:view,"
                + "notification:message:retry,notification:unsubscribe:list,"
                + "notification:unsubscribe:manage");

        Integer permCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_permission WHERE id BETWEEN 336 AND 340", Integer.class);
        assertThat(permCount).isEqualTo(5);

        String meta = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(id,':',path,':',sort_order) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_permission WHERE id BETWEEN 336 AND 340", String.class);
        assertThat(meta).isEqualTo("336:/notification/messages:1110,"
                + "337:/notification/messages:1111,"
                + "338:/notification/messages:1112,"
                + "339:/notification/unsubscribes:1113,"
                + "340:/notification/unsubscribes:1114");

        Integer bindCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE id BETWEEN 741 AND 759", Integer.class);
        assertThat(bindCount).isEqualTo(19);

        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id,'-',permission_id) ORDER BY id SEPARATOR ',') "
                        + "FROM sys_role_permission WHERE id BETWEEN 741 AND 759", String.class);
        assertThat(bindings).isEqualTo("1-336,1-337,1-338,1-339,1-340,"
                + "8-336,8-337,"
                + "9-336,9-337,9-338,"
                + "10-336,10-337,10-338,"
                + "13-336,13-337,"
                + "16-336,16-337,"
                + "17-336,17-337");

        assertThat(count(1)).isEqualTo(5);
        assertThat(count(8)).isEqualTo(2);
        assertThat(count(9)).isEqualTo(3);
        assertThat(count(10)).isEqualTo(3);
        assertThat(count(13)).isEqualTo(2);
        assertThat(count(16)).isEqualTo(2);
        assertThat(count(17)).isEqualTo(2);
    }

    @Test
    @DisplayName("模板种子 id 2..23 共 22 行，code×channel×locale 精确")
    void templateSeeds() {
        String seeds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(code,':',channel,':',locale) ORDER BY id SEPARATOR ',') "
                        + "FROM notification_template WHERE id BETWEEN 2 AND 23", String.class);
        assertThat(seeds).isEqualTo("ORDER_STATUS:EMAIL:zh-CN,ORDER_STATUS:EMAIL:en-US,"
                + "ORDER_STATUS:IN_APP:zh-CN,ORDER_STATUS:IN_APP:en-US,"
                + "TRACKING_MILESTONE:EMAIL:zh-CN,TRACKING_MILESTONE:EMAIL:en-US,"
                + "TRACKING_MILESTONE:IN_APP:zh-CN,TRACKING_MILESTONE:IN_APP:en-US,"
                + "EXCEPTION_ESCALATED:EMAIL:zh-CN,EXCEPTION_ESCALATED:EMAIL:en-US,"
                + "EXCEPTION_ESCALATED:IN_APP:zh-CN,EXCEPTION_ESCALATED:IN_APP:en-US,"
                + "EXCEPTION_ESCALATED:SMS:zh-CN,EXCEPTION_ESCALATED:SMS:en-US,"
                + "QUOTATION_ISSUED:EMAIL:zh-CN,QUOTATION_ISSUED:EMAIL:en-US,"
                + "QUOTATION_ISSUED:IN_APP:zh-CN,QUOTATION_ISSUED:IN_APP:en-US,"
                + "BOOKING_CONFIRMED:EMAIL:zh-CN,BOOKING_CONFIRMED:EMAIL:en-US,"
                + "BOOKING_CONFIRMED:IN_APP:zh-CN,BOOKING_CONFIRMED:IN_APP:en-US");

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_template WHERE id BETWEEN 2 AND 23 AND status=1",
                Integer.class);
        assertThat(count).isEqualTo(22);
    }

    @Test
    @DisplayName("V72 工单模板种子 id 24..39 共 16 行，code×channel×locale 精确")
    void ticketTemplateSeeds() {
        String seeds = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(code,':',channel,':',locale) ORDER BY id SEPARATOR ',') "
                        + "FROM notification_template WHERE id BETWEEN 24 AND 39", String.class);
        assertThat(seeds).isEqualTo("TICKET_CREATED:EMAIL:zh-CN,TICKET_CREATED:EMAIL:en-US,"
                + "TICKET_CREATED:IN_APP:zh-CN,TICKET_CREATED:IN_APP:en-US,"
                + "TICKET_STATUS:EMAIL:zh-CN,TICKET_STATUS:EMAIL:en-US,"
                + "TICKET_STATUS:IN_APP:zh-CN,TICKET_STATUS:IN_APP:en-US,"
                + "TICKET_ASSIGNED:IN_APP:zh-CN,TICKET_ASSIGNED:IN_APP:en-US,"
                + "TICKET_ESCALATED:EMAIL:zh-CN,TICKET_ESCALATED:EMAIL:en-US,"
                + "TICKET_ESCALATED:IN_APP:zh-CN,TICKET_ESCALATED:IN_APP:en-US,"
                + "TICKET_ESCALATED:SMS:zh-CN,TICKET_ESCALATED:SMS:en-US");

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_template WHERE id BETWEEN 24 AND 39 AND status=1",
                Integer.class);
        assertThat(count).isEqualTo(16);
    }

    private Integer count(int roleId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=? AND permission_id BETWEEN 336 AND 340",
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
