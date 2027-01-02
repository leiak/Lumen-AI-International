package com.lumen.integration;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.order.OrderConstants;
import com.lumen.order.entity.Order;
import com.lumen.order.entity.OrderCargo;
import com.lumen.order.entity.OrderServiceItem;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迭代 4.6 / 4.7 — V42 / V44 迁移落地断言。
 *
 * <p>十件事必须成立:
 * <ol>
 *   <li>flyway_schema_history 里有 V42 且 success=1 —— 证明 lumen-order 的
 *       src/main/resources/db/migration 被 bootstrap 扫到了 (locations: classpath:db/migration
 *       扫全 classpath, 与 lumen-cs 的 V24/V24.2/V24.3 同一机制)。</li>
 *   <li>三张新表存在且关键列齐 —— t_order / t_order_cargo / t_order_service_item。</li>
 *   <li>业务单号唯一键 uk_order_no 的列**恰好**是 (tenant_id, order_no) ——
 *       不带 deleted, 委托单号软删后永久占用, 不得复用。</li>
 *   <li>t_state_transition 里 state_machine_code='ORDER' 恰好 15 条, 转换对集合与
 *       V42 完全一致, tenant_id 全是 0 (全局行 —— 填 1 会让其它租户看不到转换规则)。</li>
 *   <li>DB 的 15 条转换与 Java 侧镜像 {@code OrderConstants.TRANSITIONS} **逐行一致**
 *       —— 两侧不再各说各话 (改了一边另一边会红)。</li>
 *   <li>状态机 guard_expression 引用的角色 code 在 sys_role 里真实存在。</li>
 *   <li>15 个权限码 (V42 的 14 个 + V43 的 customer:freight_order:update) / 3 个角色 /
 *       28 行角色权限绑定, 集合与 V42 + V43 完全一致
 *       (SUPER_ADMIN 必须显式绑到 10 个 order:* 权限 —— 不绑 admin 登录后拿不到 order:*)。</li>
 *   <li>三张表的**真实列集** (information_schema) 与**实体推导列集**相等 —— 闭环。</li>
 *   <li>flyway_schema_history 里有 V44 且 success=1 —— 证明 4.7 的品名 NOT NULL 迁移
 *       确实被执行过 (而不是「文件在, 但没跑」)。</li>
 *   <li>t_order_cargo.cargo_name_cn 这一列在 information_schema 里 IS_NULLABLE='NO'、
 *       DATA_TYPE='varchar'、CHARACTER_MAXIMUM_LENGTH=128、
 *       CHARACTER_SET_NAME='utf8mb4'、COLLATION_NAME='utf8mb4_unicode_ci'、
 *       COLUMN_DEFAULT 为 NULL —— 证明 V44 的
 *       {@code MODIFY COLUMN cargo_name_cn VARCHAR(128) NOT NULL} 真的落到了 DDL 上,
 *       且类型/长度/字符集都没被改坏 (V42 建表时它是 {@code VARCHAR(128) DEFAULT NULL},
 *       没有列级 COMMENT、没有列级 COLLATE)。</li>
 * </ol>
 *
 * <p>断言方式说明: 计数 + GROUP_CONCAT 精确集合比对, **不用 LIKE 前缀计数** ——
 * 前缀计数遇到拼写错误也会通过 (比如把 order:view 写成 order:viwe, 数量还是 14)。
 */
class OrderSchemaIT extends IntegrationBase {

    @Autowired
    JdbcTemplate jdbc;

    /** V42 + V43 seed 的 15 个权限码, 按 id 升序 —— 与迁移的 INSERT 顺序一致。 */
    private static final String EXPECTED_PERM_CODES =
            "order:view,order:create,order:edit,order:submit,order:confirm,order:cancel,"
                    + "order:void,order:operate,order:settle,order:close,"
                    + "customer:freight_order:view,customer:freight_order:create,"
                    + "customer:freight_order:confirm,customer:freight_order:cancel,"
                    + "customer:freight_order:update";

    /** V42 seed 的 3 个新角色 code, 按 id 升序。 */
    private static final String EXPECTED_ROLE_CODES = "order_sales,order_operator,order_supervisor";

    /** V42 + V43 + V46 + V48 + V49 + V50 + V51 + V52 + V53 + V54 + V56 + V57 + V58 + V59 + V60 + V61 + V62 + V63 + V64 + V65 + V66 + V67 + V70 seed 的 sys_role_permission, 按 (role_id, permission_id) 升序。 */
    private static final String EXPECTED_BINDINGS =
            "1-172,1-173,1-174,1-175,1-176,1-177,1-178,1-179,1-180,1-181,1-187,1-188,1-189,1-190,1-191,1-192,1-193,1-194,"
                    + "1-195,1-196,1-197,1-198,1-199,1-200,1-201,1-202,1-203,1-204,1-205,1-206,1-207,1-208,1-209,1-210,1-211,1-212,"
                    + "1-213,1-214,1-215,1-216,1-217,1-218,1-219,1-220,1-221,1-222,1-223,1-224,1-225,1-226,1-227,1-228,1-229,1-230,"
                    + "1-231,1-232,1-233,1-234,1-235,1-236,1-237,1-238,1-239,1-240,1-241,1-242,1-243,1-244,1-245,1-246,1-247,1-248,"
                    + "1-249,1-250,1-251,1-252,1-253,1-254,1-255,1-256,1-257,1-258,1-259,1-260,1-261,1-262,1-263,1-264,1-265,1-266,"
                    + "1-267,1-268,1-269,1-270,1-271,1-272,1-273,1-274,1-275,1-276,1-277,1-278,1-279,1-280,1-281,1-282,"
                    + "1-283,1-284,1-285,1-286,1-287,1-288,1-289,1-290,1-291,1-292,1-293,1-294,1-295,1-299,1-300,1-301,1-302,1-303,1-304,"
                    + "1-305,1-306,1-307,1-308,1-309,1-310,1-311,1-312,1-313,1-314,1-315,1-316,1-317,1-318,1-319,1-320,1-321,1-322,1-323,1-324,1-325,1-326,1-327,1-328,1-329,1-330,1-331,1-332,1-333,1-334,1-335,1-336,1-337,1-338,1-339,1-340,1-341,1-342,1-343,1-344,1-345,1-346,1-347,1-348,1-349,1-350,1-351,1-352,1-353,1-354,1-355,1-356,1-357,"
                    + "2-305,2-306,2-307,2-308,2-309,2-310,2-311,2-312,2-313,2-314,2-315,2-316,2-317,2-318,2-319,2-320,2-321,"
                    + "3-305,3-306,3-307,3-308,3-309,3-310,3-311,3-312,3-313,3-314,3-315,3-316,3-317,3-318,3-321,"
                    + "4-305,4-308,4-309,4-313,4-314,4-319,4-320,4-321,"
                    + "8-127,8-128,8-240,8-247,8-248,8-250,8-251,8-252,"
                    + "8-254,8-256,8-257,8-266,8-272,8-273,8-277,8-279,8-281,8-282,8-336,8-337,8-344,8-345,8-346,8-348,8-350,9-127,9-128,9-240,9-247,9-249,9-252,9-254,9-258,9-259,9-336,9-337,9-338,9-344,9-345,9-346,9-347,9-348,9-349,9-350,9-351,10-124,10-125,10-126,"
                    + "10-127,10-128,10-240,10-247,10-249,10-252,10-254,10-259,10-260,10-336,10-337,10-338,10-344,10-345,10-346,10-347,10-348,10-349,10-350,10-351,11-180,11-218,11-224,11-292,11-293,11-327,11-328,11-329,11-332,11-333,11-334,11-335,11-352,11-353,11-354,12-327,12-329,12-332,12-333,12-352,12-353,12-355,13-181,13-284,13-289,13-292,13-293,13-294,13-295,13-327,13-328,13-329,13-330,13-331,13-332,13-333,13-334,13-335,13-336,13-337,13-352,13-353,13-354,13-355,13-356,13-357,14-182,14-183,14-184,"
                    + "14-185,14-186,14-201,14-202,14-203,14-204,14-205,14-206,14-236,14-237,14-238,14-264,14-266,14-270,14-271,14-272,"
                    + "14-276,14-277,14-279,14-282,14-341,14-342,14-343,14-358,14-359,14-360,14-361,15-172,15-173,15-174,15-175,15-176,15-177,15-187,15-188,15-190,15-191,15-192,15-193,15-194,15-195,15-196,"
                    + "15-199,15-200,15-322,15-323,16-172,16-179,16-207,16-208,16-209,16-210,16-211,16-212,16-213,16-216,16-217,16-218,16-219,16-222,"
                    + "16-223,16-225,16-227,16-228,16-229,16-232,16-233,16-234,16-235,16-239,16-240,16-242,16-243,16-247,16-253,16-254,"
                    + "16-255,16-265,16-266,16-267,16-268,16-271,16-272,16-273,16-275,16-322,16-323,16-324,16-325,16-327,16-328,16-336,16-337,17-172,17-178,17-179,17-188,17-189,17-195,17-197,"
                    + "17-198,17-208,17-214,17-215,17-218,17-222,17-226,17-228,17-233,17-240,17-242,17-243,17-247,17-249,17-252,17-254,"
                    + "17-257,17-260,17-261,17-266,17-268,17-269,17-272,17-274,17-278,17-279,17-280,17-285,17-286,17-289,17-290,17-291,"
                    + "17-322,17-323,17-324,17-325,17-326,17-327,17-332,17-333,17-336,17-337,"
                    + "18-283,18-284,18-285,18-287,18-288,18-289,18-299,18-300,18-301,18-302,18-303,18-304,"
                    + "19-296,19-297,19-298";

    /** V42 seed 的 15 条状态转换 (from>to@guard_expression), 按 sort_order 升序。 */
    private static final String EXPECTED_TRANSITIONS =
            "DRAFT>PENDING_CONFIRM@role:order_sales,DRAFT>CANCELLED@role:order_sales,DRAFT>VOID@role:order_supervisor,"
                    + "PENDING_CONFIRM>CONFIRMED@role:customer,PENDING_CONFIRM>DRAFT@role:order_sales,"
                    + "PENDING_CONFIRM>CANCELLED@role:order_sales,PENDING_CONFIRM>VOID@role:order_supervisor,"
                    + "CONFIRMED>IN_OPERATION@role:order_operator,CONFIRMED>CANCELLED@role:order_supervisor,"
                    + "CONFIRMED>VOID@role:order_supervisor,"
                    + "IN_OPERATION>DELIVERED@role:order_operator,IN_OPERATION>CANCELLED@role:order_supervisor,"
                    + "IN_OPERATION>VOID@role:order_supervisor,"
                    + "DELIVERED>SETTLED@role:finance_ops,SETTLED>CLOSED@role:finance_manager";

    @Test
    @DisplayName("V42 已应用: flyway_schema_history 有 success 记录")
    void v42_appliedSuccessfully() {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '42' AND success = 1",
                Integer.class);
        assertThat(cnt).isEqualTo(1);
    }

    /**
     * V44 已应用: flyway_schema_history 有 success 记录。
     *
     * <p><b>为什么需要这道断言。</b> 4.7 的 {@code CargoRequest.cargoNameCn} 加了
     * {@code @NotBlank}, 但那只挡住 API 层; 真正把「品名不能为空」写进 DB 的是迁移
     * {@code V44__order_cargo_name_not_null.sql}。迁移文件在, 但没被执行 (locations 配错、
     * 文件名不是 {@code V<版本>__<描述>.sql}、被 skip) —— 没有任何测试会红, 直到线上
     * 出现一条品名为空的委托单。
     *
     * <p><b>关于「本地能不能跑」。</b> 本机 lumen 库的 flyway_schema_history 最大版本
     * 只到 V33 (实测), {@code t_order_cargo} 压根不存在, 所以本地环境**跑不到** V44。
     * 这道断言是在 testcontainers 的**全新库**上跑的 —— IT 每次重建库, Flyway 从零开始
     * 一路跑到 V42 → V43 → V44, 因此这里的 {@code version='44' AND success=1} 命中的是
     * 本次运行真正执行过的 V44, 与本机那个只到 V33 的库无关。
     */
    @Test
    @DisplayName("V44 已应用: flyway_schema_history 有 success 记录")
    void v44_appliedSuccessfully() {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '44' AND success = 1",
                Integer.class);
        assertThat(cnt).isEqualTo(1);
    }

    /**
     * {@code t_order_cargo.cargo_name_cn} 这一列确实是 NOT NULL, 且类型/长度/字符集没被改坏。
     *
     * <p><b>为什么一道 SQL 查多个字段, 而不是多条独立的 COUNT。</b>
     * {@code IS_NULLABLE} / {@code DATA_TYPE} / {@code CHARACTER_MAXIMUM_LENGTH} 这些
     * 属性在 {@code information_schema} 里是**同一行上的不同列** —— 一次
     * {@code queryForList} 把这一行取出来, 几个断言打在**同一个 map** 上, 天然保证
     * 「查的就是同一列」; 而多条独立的 COUNT 要靠多次查询 + 多次行数判定, 表达上更绕
     * —— 只能分别断言「某处存在一列 cargo_name_cn 且它 NOT NULL」「某处存在一列
     * cargo_name_cn 且它是 varchar」, 没法直接断言这几个属性落在同一行上。
     *
     * <p><b>为什么还要钉住 charset / collation / default。</b>
     * {@code MODIFY COLUMN} 会把**未显式指定的列属性重置成表默认** (实测: 一个 latin1
     * 列被改成 utf8mb4、{@code DEFAULT 'x'} 被清掉、COMMENT 被清掉)。V42 建表时
     * {@code cargo_name_cn} 是 {@code VARCHAR(128) DEFAULT NULL}, 没有列级 COMMENT、
     * 也没有列级 COLLATE; 而 {@code t_order_cargo} 的表默认恰好是 {@code utf8mb4} /
     * {@code utf8mb4_unicode_ci} —— 所以这次重置不丢东西。「重置后仍等于原始属性」
     * 是**当前这两份 DDL 的事实**, 不是 MySQL 的承诺: 将来谁改了 V44 的 DDL 或改了
     * 表的默认字符集, 这几条断言会立刻变红, 而不是等数据乱码了才发现。
     *
     * <p>断言同样跑在 testcontainers 的全新库上 (IT 每次重建库, Flyway 从零开始跑
     * V42 → V44), 所以查到的就是 V44 落地后的真实 DDL 形态 —— 本机那个只到 V33 的
     * 库连 {@code t_order_cargo} 表都没有, 谈不上验证过 V44。
     */
    @Test
    @DisplayName("t_order_cargo.cargo_name_cn 是 NOT NULL 的 VARCHAR(128)")
    void cargoNameCnIsNotNullVarchar128() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT IS_NULLABLE, DATA_TYPE, CHARACTER_MAXIMUM_LENGTH, "
                        + "CHARACTER_SET_NAME, COLLATION_NAME, COLUMN_DEFAULT "
                        + "FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order_cargo' "
                        + "AND COLUMN_NAME = 'cargo_name_cn'");

        assertThat(rows)
                .as("information_schema 里 t_order_cargo.cargo_name_cn 必须恰好命中一行 —— "
                        + "0 行说明 V44 没建出这列")
                .hasSize(1);

        Map<String, Object> col = rows.get(0);
        assertThat(col.get("IS_NULLABLE"))
                .as("cargo_name_cn 必须是 NOT NULL (V44 把它从 DEFAULT NULL 改成 NOT NULL)")
                .isEqualTo("NO");
        assertThat(col.get("DATA_TYPE"))
                .as("cargo_name_cn 的类型不能被改坏")
                .isEqualTo("varchar");
        // information_schema 的长度列在不同驱动下可能是 Long / BigInteger / Integer,
        // 统一转成字符串再比, 免得因为装箱类型不同而假红。
        assertThat(String.valueOf(col.get("CHARACTER_MAXIMUM_LENGTH")))
                .as("cargo_name_cn 的长度不能被改坏")
                .isEqualTo("128");
        assertThat(col.get("CHARACTER_SET_NAME"))
                .as("cargo_name_cn 的字符集不能被改坏 —— MODIFY COLUMN 会把未显式指定的"
                        + " 列属性重置成表默认, V44 没写 CHARSET, 靠的就是表默认 utf8mb4")
                .isEqualTo("utf8mb4");
        assertThat(col.get("COLLATION_NAME"))
                .as("cargo_name_cn 的排序规则不能被改坏 (表默认 utf8mb4_unicode_ci)")
                .isEqualTo("utf8mb4_unicode_ci");
        // ⚠️ containsKey 不能省: 键缺失时 col.get(...) 同样返回 null, 下面的
        // isNull() 会**恒绿** —— 把 COLUMN_DEFAULT 从 SELECT 里删掉, 这道断言照样过。
        // Spring 的 ColumnMapRowMapper 返回 LinkedCaseInsensitiveMap: 键存在但
        // 值为 null 时 containsKey 仍是 true —— 正好能区分「键缺失」与「值为 null」。
        assertThat(col)
                .as("SELECT 必须真的取到 COLUMN_DEFAULT 这一列 —— 键缺失时 get() 也返回 null,"
                        + " 会让下面的 isNull() 恒绿")
                .containsKey("COLUMN_DEFAULT");
        assertThat(col.get("COLUMN_DEFAULT"))
                .as("cargo_name_cn 不该有列级默认值 —— V42 建表时是 DEFAULT NULL,"
                        + " V44 改成 NOT NULL 后默认值仍是 NULL")
                .isNull();
    }

    @Test
    @DisplayName("三张新表存在且关键列齐")
    void threeTablesExist() {
        for (String t : new String[]{"t_order", "t_order_cargo", "t_order_service_item"}) {
            Integer cnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                    Integer.class, t);
            assertThat(cnt).as("表 %s 应存在", t).isEqualTo(1);
        }

        assertColumns("t_order",
                "order_no,business_type,customer_id,order_status,settlement_currency,version,deleted");
        assertColumns("t_order_cargo",
                "order_id,cargo_name_cn,hs_code,pkg_qty,weight_kg,volume_cbm,is_dangerous,version,deleted");
        assertColumns("t_order_service_item",
                "order_id,fee_type,amount,cost_amount,locked_amount,is_locked,version,deleted");
    }

    @Test
    @DisplayName("业务单号唯一键 uk_order_no 恰好是 (tenant_id, order_no) —— 不带 deleted")
    void uniqueKeyOnOrderNo() {
        // NON_UNIQUE = 0 —— 光断言索引名和列集合不够: 有人把 UNIQUE KEY 改成普通 KEY,
        // 这两条照样绿, 而「单号唯一」正是这个索引的全部意义。
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order' "
                        + "AND INDEX_NAME = 'uk_order_no' AND NON_UNIQUE = 0",
                Integer.class);
        assertThat(cnt).as("uk_order_no 必须是唯一索引").isEqualTo(2);   // 两列各一行

        String cols = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') "
                        + "FROM information_schema.STATISTICS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order' AND INDEX_NAME = 'uk_order_no'",
                String.class);
        assertThat(cols).as("uk_order_no 的列集合 —— 单号软删后必须永久占用, 不能带 deleted")
                .isEqualTo("tenant_id,order_no");
    }

    @Test
    @DisplayName("ORDER 状态机 15 条转换与 V42 一致, 且 tenant_id 全为 0")
    void orderStateTransitionsSeeded() {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code = 'ORDER' AND deleted = 0",
                Integer.class);
        assertThat(cnt).isEqualTo(15);

        Integer bad = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code = 'ORDER' AND tenant_id <> 0",
                Integer.class);
        assertThat(bad).as("状态机 seed 必须是全局行 tenant_id=0").isZero();

        String pairs = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(from_state, '>', to_state, '@', guard_expression) "
                        + "ORDER BY sort_order, from_state, to_state SEPARATOR ',') "
                        + "FROM t_state_transition WHERE state_machine_code = 'ORDER' AND deleted = 0",
                String.class);
        assertThat(pairs).as("转换对 + guard_expression 必须与 V42 seed 完全一致").isEqualTo(EXPECTED_TRANSITIONS);
    }

    @Test
    @DisplayName("状态机 guard_expression 引用的角色 code 在 sys_role 里真实存在")
    void guardExpressionsReferenceRealRoles() {
        Integer bad = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_state_transition WHERE state_machine_code = 'ORDER' AND deleted = 0 "
                        + "AND (guard_expression IS NULL "
                        + "     OR guard_expression NOT IN "
                        + "         (SELECT CONCAT('role:', code) FROM sys_role WHERE deleted = 0))",
                Integer.class);
        assertThat(bad).as("guard_expression 里的 role code 必须对得上 sys_role.code, 不能自造").isZero();
    }

    @Test
    @DisplayName("权限码 / 角色 / 绑定行集合与 V42 + V43 + V46 完全一致")
    void rbacSeeded() {
        String perms = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_permission "
                        + "WHERE deleted = 0 AND (code LIKE 'order:%' OR code LIKE 'customer:freight_order:%')",
                String.class);
        assertThat(perms).as("15 个权限码的集合 —— 前缀计数抓不到拼写错误, 这里比对全集")
                .isEqualTo(EXPECTED_PERM_CODES);

        String roles = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(code ORDER BY id SEPARATOR ',') FROM sys_role "
                        + "WHERE deleted = 0 AND code LIKE 'order\\_%'",
                String.class);
        assertThat(roles).as("3 个新角色的 code 集合").isEqualTo(EXPECTED_ROLE_CODES);

        // 覆盖「谁碰了 V42..V49 新权限 (172..252)」+「谁碰了新角色 (8/9/10/15/16/17)」两个方向 ——
        // 只查其中一边会漏掉「新角色绑到旧权限」这种越权。
        //
        // ⚠️ permission_id 的上界必须跟着最新迁移走 (V71 → 361)。上界停在 326/340/343/351/357 时, 后续迁移的权限绑定会整段失守。
        // ⚠️ 本快照超过 MySQL group_concat_max_len 默认 1024，必须先调大会话变量，否则比较串会被截断。
        jdbc.execute("SET SESSION group_concat_max_len = 10000");
        String bindings = jdbc.queryForObject(
                "SELECT GROUP_CONCAT(CONCAT(role_id, '-', permission_id) ORDER BY role_id, permission_id SEPARATOR ',') "
                        + "FROM sys_role_permission "
                        + "WHERE permission_id BETWEEN 172 AND 361 OR role_id IN (8, 9, 10, 15, 16, 17, 18, 19)",
                String.class);
        assertThat(bindings).as("V42+V43+V46+V48+V49+V50+V51+V52+V53+V54+V56+V57+V59+V60+V61+V62+V63+V64+V65+V66+V67+V68+V69 的 sys_role_permission (role_id, permission_id) 集合")
                .isEqualTo(EXPECTED_BINDINGS);

        // SUPER_ADMIN 必须显式绑到 10 个 order:* 权限 —— 不绑 admin 登录后拿不到 order:*
        Integer adminBindings = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission rp JOIN sys_permission p ON p.id = rp.permission_id "
                        + "WHERE rp.role_id = 1 AND p.deleted = 0 AND p.code LIKE 'order:%'",
                Integer.class);
        assertThat(adminBindings).isEqualTo(10);
    }

    /**
     * DB 的 15 条 ORDER 转换与 Java 侧镜像 {@code OrderConstants.TRANSITIONS} 逐行一致。
     *
     * <p><b>为什么必须有这道断言。</b> 状态机在 DB 侧 ({@code t_state_transition} seed)
     * 与 Java 侧 ({@code OrderConstants.TRANSITIONS}) 各有一份, 两份互不校验时,
     * 改了某个后续迁移的 seed 而忘了改 Java 侧, 或者反过来 —— 没有任何测试会红,
     * 直到线上出现一条「表里有但代码里没有」的转换。
     *
     * <p>断言用 {@code containsExactlyElementsOf}: 顺序敏感 + 元素逐个相等,
     * 因此「少一行」「多一行」「顺序不同」「值不同」四种偏差都会红 —— 只比 count 抓不到后两种。
     */
    @Test
    @DisplayName("DB 的 15 条 ORDER 转换与 OrderConstants.TRANSITIONS 逐行一致")
    void orderStateTransitionsMatchJavaMirror() {
        List<String> dbRows = jdbc.queryForList(
                "SELECT CONCAT(from_state, '>', to_state, '@', transition_name) "
                        + "FROM t_state_transition "
                        + "WHERE state_machine_code = 'ORDER' AND tenant_id = 0 AND deleted = 0 "
                        + "ORDER BY sort_order",
                String.class);
        List<String> javaRows = OrderConstants.TRANSITIONS.stream()
                .map(t -> t.from() + ">" + t.to() + "@" + t.action())
                .toList();

        assertThat(dbRows)
                .as("DB 的转换序列 (from>to@action, 按 sort_order) 必须与 Java 侧镜像逐行一致 —— "
                        + "少一行 / 多一行 / 顺序不同 / 值不同 都要红")
                .containsExactlyElementsOf(javaRows);
    }

    /**
     * 三张表的**真实列集**与**实体推导列集**相等 —— 这才是「实体 ↔ 表」的真正闭环。
     *
     * <p>lumen-order 里的 {@code OrderEntityColumnMappingTest} 比的是「实体推导列集 vs
     * 测试里手写的一份列名快照」, 并不读 DDL 也不读真实表; 本测试查
     * {@code information_schema.COLUMNS} 拿建表后的真实列集, 才把这条链闭上。
     *
     * <p>断言用「集合相等 (双向)」而不是只比数量 —— 多一列 / 少一列都会红。
     */
    @Test
    @DisplayName("三张表的真实列集与实体推导列集相等")
    void entityColumnsMatchRealTables() {
        assertColumnSetsEqual("t_order", Order.class);
        assertColumnSetsEqual("t_order_cargo", OrderCargo.class);
        assertColumnSetsEqual("t_order_service_item", OrderServiceItem.class);
    }

    /**
     * 断言某张表的真实列集 (information_schema) 与实体推导列集相等。
     *
     * @param table  表名
     * @param entity 对应的实体类
     */
    private void assertColumnSetsEqual(String table, Class<?> entity) {
        List<String> realColumns = jdbc.queryForList(
                "SELECT LOWER(COLUMN_NAME) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                String.class, table);
        List<String> entityColumns = columnsOf(entity);

        // containsExactlyInAnyOrderElementsOf 本身就是「双向 + 元素多重集相等」:
        // 多一列 / 少一列 / 列名对不上, 三种偏差都会红。
        assertThat(realColumns)
                .as("%s 的真实列集 (information_schema) 必须与实体推导列集完全相等", table)
                .containsExactlyInAnyOrderElementsOf(entityColumns);
    }

    /**
     * 取实体在 MyBatis-Plus 下真实推导出的列名 (主键列 + 全部字段列)。
     *
     * <p>刻意用 {@link MybatisConfiguration} 而不是裸的 {@code Configuration}:
     * 前者的构造器把 {@code mapUnderscoreToCamelCase} 置为 true, 与
     * {@code MybatisPlusAutoConfiguration} 在 Spring 容器里创建的实例口径一致
     * (它同样是 {@code new MybatisConfiguration()})。用裸 Configuration 会推出一套
     * 「驼峰原样」的列名, 与线上不符 —— 这道测试就白测了。
     */
    private static List<String> columnsOf(Class<?> entity) {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        assistant.setCurrentNamespace(entity.getName());
        TableInfo tableInfo = TableInfoHelper.initTableInfo(assistant, entity);
        List<String> columns = new ArrayList<>();
        columns.add(tableInfo.getKeyColumn());
        for (TableFieldInfo field : tableInfo.getFieldList()) {
            columns.add(field.getColumn());
        }
        return columns;
    }

    /**
     * 断言某张表**包含**期望的列 —— 少一列都算失败。
     *
     * <p>注意是「包含」不是「恰好等于」: {@code t_order} 有 55 列, 本断言只锁住
     * 本轮真正依赖的那些 (少一列 → 建单代码直接报 Unknown column)。
     *
     * @param table          表名
     * @param expectedCsv    期望列名, 逗号分隔
     */
    private void assertColumns(String table, String expectedCsv) {
        for (String col : expectedCsv.split(",")) {
            Integer cnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    Integer.class, table, col);
            assertThat(cnt).as("%s 应有列 %s", table, col).isEqualTo(1);
        }
    }
}
