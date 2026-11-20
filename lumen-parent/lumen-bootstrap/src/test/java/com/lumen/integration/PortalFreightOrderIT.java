package com.lumen.integration;

import com.lumen.common.api.R;
import com.lumen.order.OrderConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.6 / 4.7 — 门户端货运委托单 IT.
 *
 * <p>6 个端点全走一遍: 建单 → 我的列表 → 详情 → 确认 → 取消 → 自助编辑,
 * 外加四条防线: 跨客户访问 404 / 空 reason 400 / 非 DRAFT 编辑 409 /
 * 编辑一张**压根不存在**的单也 404 (body 与跨客户那条**完全一致**, 不泄露存在性)。
 *
 * <p><b>门户可见契约也在这 IT 里钉死</b> —— 已确认的单客户撤不了 (409_101),
 * 且详情不下发任何下一态 ({@code allowedNextStates} 为空数组)。
 *
 * <p><b>不直接复用 {@link PortalOrderFixtureBase}</b> —— 那个基类是为了城配配送单
 * (wms_delivery_order) 设计的, 本 IT 用的是 t_order, 表和清理逻辑都不同。
 *
 * <p><b>租户</b>: 门户 JWT 的 tid=1, 但仍带 {@code X-Tenant-Id: 1}
 * (与 {@link PortalOrderFixtureBase} 一致, 少一个变量少一个坑)。
 *
 * <p><b>必须 seed {@code t_customer_user_link} —— 否则门户登录直接 401</b>。
 * {@code PortalAuthService.login} 的流程是: 查用户 → 校验密码 →
 * {@code hasCustomerRole} (要求绑了 code='customer' 的角色) →
 * {@code listCustomerIdsForUser} (读 {@code t_customer_user_link}) →
 * <b>关联数为 0 就抛 {@code AuthException(PORTAL_NO_CUSTOMER_LINK)}</b> →
 * {@code GlobalExceptionHandler.handleAuth} 把 {@code AuthenticationException}
 * 一律翻译成 <b>HTTP 401</b> (body.code = 401 = {@code CommonErrorCode.UNAUTHORIZED};
 * 异常常量自己的 403_003 在这条路径上被丢弃)。
 * 关联数 &gt; 1 时不返 token (返 choices 让前端选客户), 只有<b>恰好 1 条</b>关联
 * 才会直接发 token。所以本 IT 给 alice / carol <b>各绑恰好一条</b>关联
 * ({@code is_primary = 1}), 两个门户用户各对应一个客户。
 *
 * <p><b>id 段</b>: 971_001 起 —— 与管理端基类的 970_001 段分开
 * ({@code PortalOrderFixtureBase} 960_001 / {@code OutboundShippedCustomerIdIT} 与
 * {@code PortalMerchantBillingFixture} 970_001 —— 后两者写的表与本 IT 无交集)。
 *
 * <p><b>用户名按用例唯一</b>: {@code sys_user} 的唯一键是
 * {@code uk_user_tenant_username (tenant_id, username)} (不带 deleted) ——
 * 用户名里带上用户 id, 用例之间就不再互相依赖 teardown 的成败。
 *
 * <p><b>teardown 的清理失败会让用例变红</b> —— 每条清理语句仍然**互相独立**执行
 * (一条失败不阻断后面 7 条), 但失败不再被 {@code System.out.println} 吞掉:
 * 失败会被收集进 {@link #cleanupFailures}, 由 {@link #cleanPortal()} 末尾统一断言。
 * 旧实现吞异常 → **出错的清理语句**看不见, suite 汇总却照样是
 * {@code Tests run: 17, Failures: 0} —— 那正是「假绿」。
 * <p>(那个 **17** 是**当时那 5 个 IT** 的合计: {@code OrderLifecycleIT} 3 +
 * {@code OrderStateMachineSeedIT} 3 + {@code OrderNumberingIT} 2 +
 * {@code OrderBillingAccrualIT} 2 + 本类 7 —— **不含 {@code OrderSchemaIT} 的 8 条**;
 * 6 个 IT 全跑是 25。4.7 又给本类加了 4 条自助编辑用例 → 11 条;
 * 4.8 再加 3 条 (代建单 409_102 且内部成本不丢 / 门户自建单 200 且来源不变 /
 * 编辑期间被并发改过 ⇒ 409_103) → 本类现 14 条。)
 * <p>(上面那些 **17 / 25 / 8** 是 **4.6 当时**的快照, 不是当前值; 现在本类 14 条 ⇒
 * 5 个 IT 合计 **24** (3+3+2+2+本类 14), 6 个 IT 全跑 **34**
 * (含 {@code OrderSchemaIT} 的 **10** 条)。)
 */
@DisplayName("PortalFreightOrder IT")
class PortalFreightOrderIT extends IntegrationBase {

    /** Portal 客户角色 id = 14 (V33 seed, code='customer')。 */
    private static final long CUSTOMER_ROLE_ID = 14L;
    private static final String ALICE_PWD = "alice-order46-pwd";
    private static final String CAROL_PWD = "carol-order46-pwd";

    private static final AtomicLong FIXTURE_ID = new AtomicLong(971_001L);

    @Autowired JdbcTemplate jdbc;
    @Autowired BCryptPasswordEncoder passwordEncoder;

    private long aliceId;
    private long carolId;
    private long customerAliceId;
    private long customerCarolId;
    private String aliceToken;
    private String carolToken;

    @BeforeEach
    void seedPortal() {
        aliceId = nextId();
        seedUser(aliceId, "alice_order_46_" + aliceId, ALICE_PWD);
        bindRole(aliceId);
        customerAliceId = nextId();
        seedCustomer(customerAliceId, "C046-ALICE-" + customerAliceId, "4.6 门户 Alice 客户");
        // 关键: 绑 customer 关联, 否则门户登录 401 (PORTAL_NO_CUSTOMER_LINK)
        bindLink(aliceId, customerAliceId);

        carolId = nextId();
        seedUser(carolId, "carol_order_46_" + carolId, CAROL_PWD);
        bindRole(carolId);
        customerCarolId = nextId();
        seedCustomer(customerCarolId, "C046-CAROL-" + customerCarolId, "4.6 门户 Carol 客户");
        bindLink(carolId, customerCarolId);

        aliceToken = login("alice_order_46_" + aliceId, ALICE_PWD);
        carolToken = login("carol_order_46_" + carolId, CAROL_PWD);
    }

    /**
     * teardown 里收集到的清理失败 (每条 = 错误消息 + SQL)。
     *
     * <p>旧实现把异常**吞掉**只 {@code System.out.println} —— 于是「**哪一条清理语句失败了**」
     * 这件事在 suite 汇总里完全看不见: **failsafe** 照样报 {@code Tests run: 17, Failures: 0}
     * （**那 5 个 IT** 的合计, 不含 {@code OrderSchemaIT}; 6 个全跑是 25）。
     * 报这条汇总的**不是 surefire 而是 failsafe** —— {@code lumen-bootstrap/pom.xml} 只配了
     * {@code maven-failsafe-plugin}, surefire 默认的 include 不匹配 {@code *IT.java},
     * 所以 {@code mvn test -Dit.test=X} 会跑 **0 个用例 = 假绿** ——
     * IT 必须走 {@code mvn -pl lumen-bootstrap verify -Dit.test=}。
     * 现在失败会被收集, 由 {@link #cleanPortal()} 末尾统一断言 → 用例变红。
     */
    private final List<String> cleanupFailures = new ArrayList<>();

    @AfterEach
    void cleanPortal() {
        // 每条语句**独立**兜底 —— 一条失败不能连累后面 7 条。
        // (旧实现的 8 条语句本来就是**各自独立**的 runQuietly 调用 —— 只有**带 CAST 的那条
        //  outbox 清理**抛 1267 被 catch 吞掉, **其余 7 条都是成功的** → 数据残留在
        //  outbox 孤儿行上)
        //
        // 「独立执行」≠「静默失败」: 失败照样被收集进 cleanupFailures, 最后统一断言。
        cleanupFailures.clear();

        // 本用例产生的 order id (数值列表) —— outbox 清理靠它做**参数化** IN, 理由见下。
        // 查 id 这一步自己也会失败 → 收进 cleanupFailures, **不中断**后面 8 条语句
        // (跟「每条语句独立」的约定一致: 一条失败不连累后面 7 条)。
        List<Long> orderIds = listOrderIds();

        // t_order_cargo **没有 customer_id 列** —— 货物明细只认 order_id,
        // 所以必须走 t_order 的子查询, 不能照抄 t_order 的过滤条件。
        // 子查询也带 tenant_id —— 外层带了内层不带, 过滤口径自相矛盾。
        runQuietly("DELETE FROM t_order_cargo WHERE tenant_id = 1 AND order_id IN "
                + "(SELECT id FROM t_order WHERE tenant_id = 1 AND customer_id IN (?, ?))",
                customerAliceId, customerCarolId);
        runQuietly("DELETE FROM t_order_service_item WHERE tenant_id = 1 AND order_id IN "
                + "(SELECT id FROM t_order WHERE tenant_id = 1 AND customer_id IN (?, ?))",
                customerAliceId, customerCarolId);
        // outbox 按 aggregate_id 精确删 —— 不能写成 "aggregate_type='ORDER'" 一把梭:
        // 那会连带删掉本租户其它用例产生的 ORDER 事件, 且 t_event_outbox.tenant_id 允许 NULL
        // (跨租户事件留 NULL), 带 tenant_id=1 会漏删。
        //
        // ⚠ 这条语句**不能**"简化"回 `aggregate_id IN (SELECT CAST(id AS CHAR) FROM t_order ...)`:
        //   t_event_outbox.aggregate_id 是 VARCHAR(64), 表 collation = utf8mb4_unicode_ci;
        //   而 CAST(id AS CHAR) 是**表达式** —— 它带的 collation 是**连接** collation
        //   (MySQL 8 默认 utf8mb4_0900_ai_ci, 与建表的 --collation-server 无关)。
        //   「列 vs 表达式」比较时两边的 collation 都是 IMPLICIT 且互不相同 →
        //   MySQL 直接报 error 1267 Illegal mix of collations, 这条 DELETE 从来没成功过。
        //   改成「Java 侧查出 order id + 参数化 IN (?, ?, ...)」: 参数走的是**字面量**语义,
        //   比较时采用**列的** collation, 不存在「列 vs 表达式」的冲突 ——
        //   与 OrderAdminFixtureBase / PortalOrderFixtureBase 的 aggregate_id = ? 写法一致。
        if (!orderIds.isEmpty()) {
            runQuietly("DELETE FROM t_event_outbox WHERE aggregate_type = 'ORDER' AND aggregate_id IN ("
                    + placeholders(orderIds.size()) + ")",
                    orderIds.stream().map(String::valueOf).toArray());
        }
        runQuietly("DELETE FROM t_order WHERE tenant_id = 1 AND customer_id IN (?, ?)",
                customerAliceId, customerCarolId);
        runQuietly("DELETE FROM t_customer_user_link WHERE tenant_id = 1 AND user_id IN (?, ?)",
                aliceId, carolId);
        runQuietly("DELETE FROM sys_user_role WHERE tenant_id = 1 AND user_id IN (?, ?)", aliceId, carolId);
        runQuietly("DELETE FROM sys_user WHERE tenant_id = 1 AND id IN (?, ?)", aliceId, carolId);
        runQuietly("DELETE FROM wms_customer WHERE tenant_id = 1 AND id IN (?, ?)",
                customerAliceId, customerCarolId);

        // 8 条语句跑完 → 断言一条都没失败。
        // 「每条独立执行」的行为不变 (一条失败不阻断后面 7 条), 只是失败不再被吞掉:
        // 清理失败 = 数据残留 = 下一轮用例被污染 = 必须让**本用例**变红。
        assertThat(cleanupFailures)
                .as("teardown 清理失败 —— 数据会残留到后续用例, 视为用例失败")
                .isEmpty();
    }

    /**
     * teardown 里的单条 SQL —— 失败**收集**起来 (不打断后面的语句), 最后统一断言。
     *
     * <p>与旧实现的区别: 旧实现只打印就吞掉 → 清理失败对 suite 汇总**完全不可见**;
     * 现在失败会进 {@link #cleanupFailures}, 由 {@link #cleanPortal()} 末尾断言 → 用例变红。
     */
    private void runQuietly(String sql, Object... args) {
        try {
            jdbc.update(sql, args);
        } catch (Exception e) {
            String detail = "[teardown] 清理失败: " + e.getMessage() + " | sql=" + sql;
            System.out.println(detail);
            cleanupFailures.add(detail);
        }
    }

    /**
     * 本用例产生的 order id (数值列表)。
     *
     * <p>outbox 清理需要把 order id 转成字符串跟 {@code t_event_outbox.aggregate_id} 比,
     * 但**转换必须在 Java 侧做** —— 见 {@link #cleanPortal()} 里 outbox 那条语句的注释:
     * 在 SQL 里写 {@code CAST(id AS CHAR)} 会引入「列 vs 表达式」的 collation 冲突 (1267)。
     *
     * <p>查 id 失败时不抛 —— 收进 {@link #cleanupFailures} 并返回空列表,
     * 让后面 7 条语句照常执行 (「每条语句独立」的约定), 最后由断言把用例判红。
     */
    private List<Long> listOrderIds() {
        try {
            return jdbc.queryForList(
                    "SELECT id FROM t_order WHERE tenant_id = 1 AND customer_id IN (?, ?)",
                    Long.class, customerAliceId, customerCarolId);
        } catch (Exception e) {
            String detail = "[teardown] 清理失败: " + e.getMessage()
                    + " | sql=SELECT id FROM t_order WHERE tenant_id = 1 AND customer_id IN (?, ?)";
            System.out.println(detail);
            cleanupFailures.add(detail);
            return List.of();
        }
    }

    /** 生成 {@code ?, ?, ?} 这样的占位符串 (长度 = 个数)。 */
    private static String placeholders(int n) {
        return String.join(", ", java.util.Collections.nCopies(n, "?"));
    }

    // ================================================================
    //  用例
    // ================================================================

    @Test
    @DisplayName("建单 → 我的列表 → 详情: 归属正确")
    void createListDetail_works() {
        HttpHeaders h = portalHeaders(aliceToken);

        ResponseEntity<R> create = postJson("/api/customer/freight-order", createBody(), h);
        assertThat(create.getStatusCode().value()).isEqualTo(200);
        Map<String, Object> created = dataOf(create);
        Long id = ((Number) created.get("id")).longValue();
        assertThat(created.get("orderStatus")).isEqualTo("DRAFT");
        // 归属取自门户 token 的 active_customer_id claim —— 客户端 body 里没有 customerId 可传
        assertThat(((Number) created.get("customerId")).longValue()).isEqualTo(customerAliceId);

        // 我的列表 —— 只应有自己建的单
        ResponseEntity<R> list = getJson("/api/customer/freight-order?current=1&size=20", h);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        List<?> records = (List<?>) dataOf(list).get("records");
        assertThat(records).hasSize(1);
        assertThat(((Number) ((Map<?, ?>) records.get(0)).get("id")).longValue()).isEqualTo(id);

        // 详情
        ResponseEntity<R> detail = getJson("/api/customer/freight-order/" + id, h);
        assertThat(detail.getStatusCode().value()).isEqualTo(200);
        Map<String, Object> d = dataOf(detail);
        assertThat(d.get("orderNo")).isEqualTo(created.get("orderNo"));
        assertThat((List<?>) d.get("cargo")).hasSize(1);
    }

    @Test
    @DisplayName("跨客户访问详情 → 404 (不泄露存在性)")
    void crossCustomerDetail_returns404() {
        HttpHeaders h = portalHeaders(aliceToken);
        ResponseEntity<R> create = postJson("/api/customer/freight-order", createBody(), h);
        Long id = ((Number) dataOf(create).get("id")).longValue();

        // Carol 访问 Alice 的单 —— 必须 404, 不是 403
        ResponseEntity<R> resp = getJson("/api/customer/freight-order/" + id, portalHeaders(carolToken));
        assertThat(resp.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    @DisplayName("客户确认: PENDING_CONFIRM → CONFIRMED, 且内部成本字段被抹掉")
    void confirm_movesToConfirmed() {
        Long id = seedOrder(customerAliceId, "PENDING_CONFIRM");

        ResponseEntity<R> resp = postJson("/api/customer/freight-order/" + id + "/confirm", null,
                portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("CONFIRMED");

        // 读出侧的内部成本裁剪: 库里那行服务项的 supplier_id / cost_amount 是有值的,
        // 门户响应里必须被抹成 null (Task 7 的 stripInternalCost)。
        List<?> items = (List<?>) dataOf(resp).get("serviceItems");
        assertThat(items).hasSize(1);
        Map<?, ?> item = (Map<?, ?>) items.get(0);
        assertThat(item.get("supplierId")).as("门户不能看到我方供应商").isNull();
        assertThat(item.get("costAmount")).as("门户不能看到我方成本").isNull();
    }

    @Test
    @DisplayName("客户取消: PENDING_CONFIRM → CANCELLED")
    void cancel_movesToCancelled() {
        Long id = seedOrder(customerAliceId, "PENDING_CONFIRM");

        ResponseEntity<R> resp = postJson("/api/customer/freight-order/" + id + "/cancel",
                "{\"reason\":\"客户临时取消这批货\"}", portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(statusOf(id)).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("取消原因为空 → 400 (code 400_103)")
    void cancel_blankReason_returns400() {
        Long id = seedOrder(customerAliceId, "PENDING_CONFIRM");

        ResponseEntity<R> resp = postJson("/api/customer/freight-order/" + id + "/cancel",
                "{\"reason\":\"  \"}", portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(400);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(400_103);
    }

    /**
     * <b>门户撤单的状态闸</b> —— 已确认 ({@code CONFIRMED}) 的单客户撤不了。
     *
     * <p>V42 里 {@code CONFIRMED → CANCELLED} 的 guard 是 {@code role:order_supervisor}
     * —— 那是**我方主管**的撤单动作 (合同已成立), 门户端不开放。
     * 客户撞到的是 {@code OrderErrorCode.STATE_TRANSITION_INVALID} = 409_101 / HTTP 409。
     */
    @Test
    @DisplayName("取消已确认的单 → 409 (code 409_101, 客户无权自助撤单)")
    void cancel_confirmedOrder_returns409() {
        Long id = seedOrder(customerAliceId, "CONFIRMED");

        ResponseEntity<R> resp = postJson("/api/customer/freight-order/" + id + "/cancel",
                "{\"reason\":\"客户临时取消这批货\"}", portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(409);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(409_101);
        // 状态没被动过 —— 409 是「拒」不是「撤」
        assertThat(statusOf(id)).isEqualTo("CONFIRMED");
    }

    /**
     * <b>门户详情只下发客户点得到的下一态</b> —— 已确认的单一张按钮都不该下发。
     *
     * <p>管理端那张整张状态机的出边 (含 {@code CANCELLED} / {@code VOID} / {@code IN_OPERATION})
     * 直接返给客户, 等于把「取消委托」按钮画在一张客户撤不掉的单上。
     */
    @Test
    @DisplayName("已确认的单: 详情 allowedNextStates 为空数组")
    void detail_confirmedOrder_hasNoAllowedNextStates() {
        Long id = seedOrder(customerAliceId, "CONFIRMED");

        ResponseEntity<R> resp = getJson("/api/customer/freight-order/" + id, portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        List<?> allowed = (List<?>) dataOf(resp).get("allowedNextStates");
        assertThat(allowed).as("已确认的单不应下发任何下一态").isNotNull().isEmpty();
    }

    // ================================================================
    //  4.7 — 门户自助编辑
    // ================================================================

    /**
     * 门户自助编辑的正路: 自己的 DRAFT 单 → 200, 字段已更新, {@code editable=true}。
     */
    @Test
    @DisplayName("门户自助编辑: DRAFT 的自己的单 → 200, 字段已更新, editable=true")
    void update_ownDraft_works() {
        HttpHeaders h = portalHeaders(aliceToken);
        ResponseEntity<R> create = postJson("/api/customer/freight-order", createBody(), h);
        Long id = ((Number) dataOf(create).get("id")).longValue();

        ResponseEntity<R> resp = putJson("/api/customer/freight-order/" + id,
                createBody().replace("上海洋山港", "宁波舟山港"), h);

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        Map<String, Object> d = dataOf(resp);
        assertThat(d.get("originAddress")).isEqualTo("宁波舟山港");
        // DRAFT → 门户可自助编辑
        assertThat(d.get("editable")).isEqualTo(Boolean.TRUE);
    }

    /**
     * 归属边界: 客户改不了别人的单 —— 404 而不是 403 (不泄露存在性)。
     *
     * <p><b>body 也钉死</b> —— 不只断言 HTTP 码, 还断言 {@code code=404_101} /
     * {@code message="委托单不存在"}。光断言状态码的话, 「存在但不属于你」被说成
     * 别的消息 (比如 403 「无权访问」) 照样绿 —— 那就是泄露。
     */
    @Test
    @DisplayName("门户自助编辑: 跨客户 → 404 (不泄露存在性)")
    void update_otherCustomerOrder_returns404() {
        Long id = seedOrder(customerAliceId, "DRAFT");

        ResponseEntity<R> resp = putJson("/api/customer/freight-order/" + id,
                createBody(), portalHeaders(carolToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(404);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(404_101);
        assertThat(resp.getBody().getMessage()).isEqualTo("委托单不存在");
    }

    /**
     * <b>「压根不存在」与「存在但不属于你」必须长得一模一样</b>。
     *
     * <p>实现上两条路径都落到 {@code OrderErrorCode.ORDER_NOT_FOUND} (404_101
     * 「委托单不存在」), 所以 body 天然相同 —— 但这条性质<b>没有被任何断言锁着</b>,
     * 将来有人给「跨客户」单独换个码位 (比如 403_101「无权访问该委托单」),
     * 测试不会红, 而泄露已经发生了。这条用例把两个 body 摆在一起比。
     */
    @Test
    @DisplayName("门户自助编辑: 单号不存在 → 404, body 与跨客户那条完全一致")
    void update_nonExistentOrder_returns404SameBodyAsCrossCustomer() {
        Long id = seedOrder(customerAliceId, "DRAFT");

        // (1) 存在但属于 Alice → Carol 编辑 → 404
        ResponseEntity<R> cross = putJson("/api/customer/freight-order/" + id,
                createBody(), portalHeaders(carolToken));
        assertThat(cross.getStatusCode().value()).isEqualTo(404);

        // (2) 压根不存在的单 → Alice 编辑 → 也 404
        ResponseEntity<R> missing = putJson("/api/customer/freight-order/999999999",
                createBody(), portalHeaders(aliceToken));
        assertThat(missing.getStatusCode().value()).isEqualTo(404);

        // 两个 body 的 code / message 必须一致 —— 区分开就是在泄露存在性
        assertThat(cross.getBody()).isNotNull();
        assertThat(missing.getBody()).isNotNull();
        assertThat(missing.getBody().getCode())
                .as("「不存在」与「不属于你」必须同一个码位").isEqualTo(cross.getBody().getCode());
        assertThat(missing.getBody().getMessage())
                .as("「不存在」与「不属于你」必须同一句提示").isEqualTo(cross.getBody().getMessage());
    }

    /**
     * 状态闸: 门户自助编辑<b>只允许 DRAFT</b> ——
     * {@code PENDING_CONFIRM} 是「已提交待客户确认」, 销售手上已经有一版,
     * 客户此刻改动会让销售手上的版本失效, 所以 409。
     */
    @Test
    @DisplayName("门户自助编辑: PENDING_CONFIRM 的单 → 409 (门户自助编辑只允许 DRAFT)")
    void update_pendingConfirm_returns409() {
        Long id = seedOrder(customerAliceId, "PENDING_CONFIRM");

        ResponseEntity<R> resp = putJson("/api/customer/freight-order/" + id,
                createBody(), portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value()).isEqualTo(409);
    }

    // ================================================================
    //  4.8 — 委托单编辑一致性 (来源闸 + 乐观锁)
    // ================================================================

    /**
     * 4.8 — **我方代建的单, 客户改不了**; 而且**内部成本一行都没被动过**。
     *
     * <p>这是缺陷 2 的**端到端断言** —— 单测只能证明「没调 updateById」,
     * IT 才能证明「库里没被动」。门户的编辑是「删旧行 + 插新行」,
     * 内部成本字段客户送不回来 ⇒ 放行一次就永久丢失。
     *
     * <p><b>为什么码位是 409_102 而不是 404</b> —— 来源闸抛的是
     * {@code OrderErrorCode.ORDER_NOT_EDITABLE} (409_102「当前状态不可编辑」),
     * 与状态闸同一个码位: 两道闸都是「这张单现在客户改不了」, 对客户是同一件事。
     *
     * <p><b>数值断言为什么统一按 {@code Number} 取</b> ——
     * {@code queryForMap} 拿回的 Java 类型随列型走 ({@code supplier_id BIGINT} → Long,
     * {@code deleted TINYINT} → Integer), 直接 {@code isEqualTo(999)} 会踩
     * 「Long(999).equals(Integer(999)) == false」的坑 ⇒ 统一 {@code longValue()}。
     *
     * <p><b>码位相同 ⇒ 还要断言消息</b> —— 来源闸与状态闸抛的是**同一个**码位
     * ({@code ORDER_NOT_EDITABLE} 409_102)。本用例的 fixture 是 DRAFT (状态闸放行),
     * 所以 409_102 只能来自来源闸 —— 但那是**当前实现**的推论, 不是断言。
     * 补一句消息断言 (与 {@code OrderServiceImpl} 里那句一字不差),
     * 才能把「拒的是哪一道闸」钉死: 将来有人调闸的先后顺序或改
     * {@code PORTAL_EDITABLE_STATES}, 这条用例会红, 而不是「因为别的理由绿」。
     *
     * <p><b>「一行都没被动过」靠主键证明</b> —— 只数 {@code deleted = 0} 的行数
     * **锁不住**「没被软删重插」: 门户的编辑正是「软删旧行 + 插新行」,
     * 改完之后存活行数**仍然是 1**。⇒ 操作前把两行的主键存下来,
     * 事后断言**主键未变** + **总行数 (含软删) 未变**。
     */
    @Test
    @DisplayName("门户自助编辑: 我方代建的单 → 409, 且 supplier_id / cost_amount 原样保住")
    void update_adminCreatedOrder_returns409AndKeepsInternalCost() {
        Long id = seedOrder(customerAliceId, "DRAFT", OrderConstants.CHANNEL_ADMIN);
        Integer versionBefore = jdbc.queryForObject(
                "SELECT version FROM t_order WHERE id = ?", Integer.class, id);
        // 「一行都没被动过」要靠**主键未变**来证明 —— 只数 deleted=0 的行数锁不住
        // 「被软删重插」(删旧插新之后存活行数仍然是 1)。
        Long serviceItemId = jdbc.queryForObject(
                "SELECT id FROM t_order_service_item WHERE order_id = ? AND deleted = 0", Long.class, id);
        Long cargoId = jdbc.queryForObject(
                "SELECT id FROM t_order_cargo WHERE order_id = ? AND deleted = 0", Long.class, id);

        ResponseEntity<R> resp = putJson("/api/customer/freight-order/" + id,
                createBody(), portalHeaders(aliceToken));

        assertThat(resp.getStatusCode().value())
                .as("我方代建的单: 门户编辑必须被拒 (409)").isEqualTo(409);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode())
                .as("来源闸的码位 = ORDER_NOT_EDITABLE (409_102)").isEqualTo(409_102);
        assertThat(resp.getBody().getMessage())
                .as("必须来自来源闸 —— 状态闸对 DRAFT 是放行的")
                .isEqualTo("该委托单由我方代建, 无法自助编辑, 请联系客服修改");

        // ---- 内部成本没被动过 (这才是本用例的重点) ----
        //
        // 断言顺序是刻意的: **先查「行没被动过」, 再查「行里的值没被动过」**。
        // 「编辑真落库」时 (软删旧行 + 插新行), 下面那条不带 deleted 过滤的
        // queryForMap 会拿到 **2 行** ⇒ 先抛 IncorrectResultSizeDataAccessException;
        // 就算只拿到 1 行, supplier_id 也是 null ⇒ 拆箱 NPE。
        // ⇒ 把「主键未变 + 总行数 (含软删) 未变」这两组断言提到**前面**:
        // 编辑真落库时**第一道就红**, 报的是设计好的那句
        // 「服务项没被删掉重插 (主键应与操作前一致)」, 后面的行数异常 / NPE 根本走不到。
        //
        // 服务项: 主键未变 ⇒ 行没被删掉重插; 总行数 (含软删) 未变 ⇒ 没有多出被软删的旧行
        assertThat(jdbc.queryForObject(
                "SELECT id FROM t_order_service_item WHERE order_id = ? AND deleted = 0", Long.class, id))
                .as("服务项没被删掉重插 (主键应与操作前一致)").isEqualTo(serviceItemId);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_order_service_item WHERE order_id = ?", Integer.class, id))
                .as("服务项总行数没变 (含已被软删的行)").isEqualTo(1);
        // 货物明细同理
        assertThat(jdbc.queryForObject(
                "SELECT id FROM t_order_cargo WHERE order_id = ? AND deleted = 0", Long.class, id))
                .as("货物明细没被删掉重插 (主键应与操作前一致)").isEqualTo(cargoId);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_order_cargo WHERE order_id = ?", Integer.class, id))
                .as("货物明细总行数没变 (含已被软删的行)").isEqualTo(1);
        // 走到这里才说明「行还是原来那一行」 ⇒ 接着查行里的内部成本
        Map<String, Object> item = jdbc.queryForMap(
                "SELECT supplier_id, cost_amount, deleted FROM t_order_service_item WHERE order_id = ?",
                id);
        assertThat(((Number) item.get("supplier_id")).longValue())
                .as("我方供应商没被动过").isEqualTo(999L);
        assertThat((BigDecimal) item.get("cost_amount"))
                .as("我方成本额没被动过").isEqualByComparingTo(BigDecimal.valueOf(800));
        assertThat(((Number) item.get("deleted")).intValue())
                .as("服务项没被软删").isEqualTo(0);
        // 主表也没动 (状态没变、version 没被顶)
        assertThat(statusOf(id)).isEqualTo("DRAFT");
        Integer versionAfter = jdbc.queryForObject(
                "SELECT version FROM t_order WHERE id = ?", Integer.class, id);
        assertThat(versionAfter).isEqualTo(versionBefore);
    }

    /**
     * 4.8 — 门户自建的单客户**能**编辑 (来源闸不能误伤正路),
     * 且编辑**不会**把建单来源改掉 (编辑路径不碰这一列)。
     */
    @Test
    @DisplayName("门户自助编辑: 门户自建的 DRAFT 单 → 200, 且 created_channel 仍是 PORTAL")
    void update_portalCreatedOrder_worksAndKeepsChannel() {
        HttpHeaders h = portalHeaders(aliceToken);
        ResponseEntity<R> create = postJson("/api/customer/freight-order", createBody(), h);
        Long id = ((Number) dataOf(create).get("id")).longValue();

        String channelAfterCreate = jdbc.queryForObject(
                "SELECT created_channel FROM t_order WHERE id = ?", String.class, id);
        assertThat(channelAfterCreate).isEqualTo(OrderConstants.CHANNEL_PORTAL);

        ResponseEntity<R> resp = putJson("/api/customer/freight-order/" + id,
                createBody().replace("上海洋山港", "宁波舟山港"), h);

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(dataOf(resp).get("originAddress")).isEqualTo("宁波舟山港");
        String channelAfterEdit = jdbc.queryForObject(
                "SELECT created_channel FROM t_order WHERE id = ?", String.class, id);
        assertThat(channelAfterEdit).isEqualTo(OrderConstants.CHANNEL_PORTAL);
    }

    /**
     * 4.8 — 乐观锁: 门户编辑**期间**有人改了这张单 ⇒ 409_103 (不是静默覆盖)。
     *
     * <p><b>怎么把「期间」造出来 (确定性的, 不靠 sleep 赌概率)</b>:
     * <ol>
     *   <li>测试线程用一条**自己的**连接把 {@code version} 顶掉但**不提交**
     *       —— 这条连接持有该行的 X 锁, 门户请求的 UPDATE 会被它挡住;</li>
     *   <li>门户请求在另一个线程里发出: 它的 {@code selectById} 是 REPEATABLE READ 下的
     *       **快照读** (不加锁, 也不看见我们那条未提交的 version) ⇒ 读到的是**旧 version**;</li>
     *   <li>门户请求随后执行头部 UPDATE (带 {@code WHERE version = 旧 version})
     *       ⇒ 被我们的 X 锁挡住 ⇒ 进入 <b>LOCK WAIT</b>;</li>
     *   <li>测试线程等到真的看到**行锁等待** (说明请求的读已经发生、已经卡在写上;
     *       判据是**实例级**全局计数, 口径与唯一性前提见 {@link #awaitRowLockWait()}),
     *       再提交我们的 version 顶号;</li>
     *   <li>门户请求的 UPDATE 醒来: 当前读看到 version 已是新值 ⇒ 命中 0 行
     *       ⇒ {@code ORDER_CONFLICT} (409_103)。</li>
     * </ol>
     *
     * <p><b>为什么必须等到「有事务在等锁」</b> —— 直接提交的话, 门户请求可能还没读到快照
     * 就读到了新 version ⇒ 那次编辑会成功 ⇒ 用例变成随机的。
     */
    @Test
    @DisplayName("门户自助编辑: 编辑期间该单被并发改过 → 409_103 (乐观锁)")
    void update_concurrentModification_returns409_103() throws Exception {
        Long id = seedOrder(customerAliceId, "DRAFT", OrderConstants.CHANNEL_PORTAL);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<ResponseEntity<R>> pending = null;
        try (Connection conn = jdbc.getDataSource().getConnection()) {
            conn.setAutoCommit(false);
            // 把 version 顶掉但**先不提交** —— 同时持有该行的 X 锁
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE t_order SET version = version + 1 WHERE id = ?")) {
                ps.setLong(1, id);
                assertThat(ps.executeUpdate()).as("顶 version 应命中 1 行").isEqualTo(1);
            }

            // 前置条件: 本实例上此刻**没有**任何事务在等行锁。
            // 判据读的是**实例级全局计数**, 不是「我们这条事务」⇒
            // 若此刻已有别的等锁事务, 「计数 ≥ 1」就分不清是谁在等 ⇒ 先卡死这个前提。
            assertThat(rowLockWaitCount())
                    .as("发请求前本实例上不该有等锁事务 —— 否则并发用例的判据不唯一")
                    .isZero();

            pending = pool.submit(
                    () -> putJson("/api/customer/freight-order/" + id, createBody(),
                            portalHeaders(aliceToken)));

            awaitRowLockWait();
            conn.commit();

            ResponseEntity<R> resp = pending.get(60, TimeUnit.SECONDS);
            assertThat(resp.getStatusCode().value())
                    .as("编辑期间该单被并发改过 → 必须 409 (乐观锁顶掉, 不是静默覆盖)")
                    .isEqualTo(409);
            assertThat(resp.getBody()).isNotNull();
            assertThat(resp.getBody().getCode())
                    .as("码位 = ORDER_CONFLICT (409_103)").isEqualTo(409_103);
            // 「没被静默覆盖」: seed 的 INSERT 没写 origin_address (DEFAULT NULL) ⇒
            // 编辑若真的落库, 它会变成「上海洋山港」; 这里断言它仍是 NULL。
            assertThat(jdbc.queryForObject("SELECT origin_address FROM t_order WHERE id = ?", String.class, id))
                    .as("并发冲突后不该有任何字段被写进去 (origin_address 仍应是 NULL)")
                    .isNull();
        } finally {
            // 让请求一定在 teardown **之前**结束 —— 否则它可能在 teardown 的 DELETE 之后
            // 才提交, 插出**清不掉的孤儿行** (子表清理是「按 t_order 子查询删」)。
            // shutdownNow 取消不了它 (HttpClient5 的阻塞 socket 读不响应线程中断)。
            if (pending != null) {
                try {
                    pending.get(30, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    pending.cancel(true);
                }
            }
            pool.shutdownNow();
        }
    }

    /**
     * 等到**真的**有事务在等行锁 —— 这是并发用例的前置条件, 等不到就**失败** (不许跳过)。
     *
     * <p><b>判据为什么不是 {@code information_schema.INNODB_TRX.trx_state = 'LOCK WAIT'}</b> ——
     * 那张表要 {@code PROCESS} 权限, 而容器里的应用账号 ({@code lumen}) 只有
     * {@code GRANT ALL ON lumen.*} ⇒ 查它直接报
     * {@code "Access denied; you need (at least one of the) PROCESS privilege(s)"}。
     * ({@code performance_schema.data_lock_waits} / {@code sys.innodb_lock_waits} 同样被拒:
     * {@code SELECT command denied}。)本机实测: 这个用例第一次跑就是这么红的,
     * 不是逻辑错, 是权限不够。
     *
     * <p><b>改用 {@code SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_current_waits'}</b> ——
     * 全局状态变量, <b>不需要任何特权</b> (实测 {@code lumen} 账号可读)。
     *
     * <p><b>口径要说准: 这是「实例级」全局计数</b> —— 它数的是本实例上**任意**事务
     * 在等**任意**表的行锁, **不是**「我们这条门户请求」。
     * ⇒ 计数 ≥ 1 只说明「**有**事务卡在行锁上」;
     * 之所以能断定**就是我们的门户请求**, 靠的是发请求**之前**的前置断言
     * ({@link #update_concurrentModification_returns409_103} 里那条
     * 「此刻计数必须为 0」) —— 那时本实例上没有别的等锁事务。
     *
     * <p><b>为什么我们自己的锁不会把计数顶成 1</b> —— 用例里那条连接是**持锁方**
     * (它持着 t_order 那行的 X 锁), 持锁方**自己没在等** ⇒ 它不计入「等锁计数」;
     * 真正在等锁的是门户请求那条 ⇒ 计数 ≥ 1 说的就是它。
     *
     * <p><b>唯一性是「几乎」不是「绝对」</b> —— 在本仓当前的**串行** IT 环境下,
     * 前置断言之后新出现的等锁者**几乎只能是**我们的请求;
     * 残留窗口 (前置断言之后**新起**的无关等锁) 的后果是**红**、**不是假绿**
     * (那会让用例以「等锁判据不成立」失败, 而不是悄悄放过一次静默覆盖)。
     *
     * <p><b>残留风险</b>: 若将来把 IT 并行化、或同一容器里还有别的模块在跑 IT,
     * 这个判据就不再唯一 ⇒ 需要改成按行/按线程维度判定。
     *
     * <p><b>不许跳过</b> —— {@code assumeTrue} 跳过 = 假绿: 并发断言根本没跑过,
     * suite 汇总却照样是绿的。
     */
    private void awaitRowLockWait() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (rowLockWaitCount() > 0) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("等 20s 仍没看到行锁等待 —— 并发用例的前置条件没成立");
    }

    /**
     * 本实例上当前正在等待行锁的事务数 —— {@code Innodb_row_lock_current_waits}。
     *
     * <p><b>实例级全局计数</b> (本实例上**任意**事务在等**任意**表的行锁),
     * 不是「本用例这条事务」的计数 —— 拿它当判据必须配合
     * 「发请求前先断言它为 0」的前置条件 (见 {@link #awaitRowLockWait()} 的说明)。
     *
     * <p>用列**序号**(第 2 列 = {@code Value})而不是列名取值:
     * {@code SHOW GLOBAL STATUS} 的列标签大小写随驱动/版本变, 取序号更稳。
     */
    private int rowLockWaitCount() {
        List<Integer> waits = jdbc.query(
                "SHOW GLOBAL STATUS LIKE 'Innodb_row_lock_current_waits'",
                (rs, rowNum) -> Integer.parseInt(rs.getString(2).trim()));
        return waits.isEmpty() ? 0 : waits.get(0);
    }

    // ================================================================
    //  helpers
    // ================================================================

    private long nextId() {
        return FIXTURE_ID.incrementAndGet();
    }

    private void seedUser(long id, String username, String rawPassword) {
        jdbc.update(
            "INSERT INTO sys_user (id, tenant_id, username, password_hash, real_name, status, "
                + "version, deleted, created_at, updated_at) "
                + "VALUES (?, 1, ?, ?, ?, 1, 0, 0, NOW(), NOW())",
            id, username, passwordEncoder.encode(rawPassword), username);
    }

    private void bindRole(long userId) {
        long pk = Math.abs(System.nanoTime()) % 2_000_000_000L;
        try {
            jdbc.update(
                "INSERT INTO sys_user_role (id, user_id, role_id, tenant_id, created_at) "
                    + "VALUES (?, ?, ?, 1, NOW())", pk, userId, CUSTOMER_ROLE_ID);
        } catch (Exception dup) {
            // already bound
        }
    }

    /**
     * 绑客户关联 —— <b>门户登录的前提</b>。
     *
     * <p>{@code PortalAuthService.login} 靠它决定「能不能拿到 token」:
     * 0 条关联 → 抛 {@code AuthException(PORTAL_NO_CUSTOMER_LINK)} → HTTP 401;
     * &gt; 1 条 → 不发 token, 返 choices;
     * 恰好 1 条 → 直接发 token。所以这里<b>一个用户只绑一条</b>, is_primary=1。
     */
    private void bindLink(long userId, long customerId) {
        long pk = Math.abs(System.nanoTime()) % 2_000_000_000L;
        jdbc.update(
            "INSERT INTO t_customer_user_link (id, tenant_id, user_id, customer_id, is_primary, "
                + "deleted, version, created_at, updated_at) VALUES (?, 1, ?, ?, ?, 0, 1, NOW(), NOW())",
            pk, userId, customerId, 1);
    }

    private void seedCustomer(long id, String code, String name) {
        jdbc.update(
            "INSERT INTO wms_customer (id, tenant_id, code, name, deleted, version, created_at, updated_at) "
                + "VALUES (?, 1, ?, ?, 0, 1, NOW(), NOW())", id, code, name);
    }

    /**
     * 预置一条指定状态的委托单 (含 1 条货物 + 1 条服务项)。
     *
     * <p><b>建单来源默认 PORTAL</b> —— 4.8 起门户编辑多了一道「来源闸」,
     * 而本方法直接 INSERT {@code t_order}: 不显式写 {@code created_channel} 的话,
     * 新列的 {@code DEFAULT 'ADMIN'} 会把 seed 出来的单全变成「我方代建」
     * ⇒ 门户编辑的既有用例会因**来源闸**而 409 (而不是 200)。
     * 所以这里默认 PORTAL。
     *
     * <p>服务项上带 {@code supplier_id=999} / {@code cost_amount=800} ——
     * 让「门户读出侧抹掉内部成本」这条断言有东西可抹 (库里确实有值)。
     * 金额 amount=1000 让 confirm 的 {@code requirePositiveAmount} 守卫能过。
     */
    private Long seedOrder(long customerId, String status) {
        return seedOrder(customerId, status, OrderConstants.CHANNEL_PORTAL);
    }

    /** 指定建单来源的 seed —— {@code CHANNEL_ADMIN} = 我方代建 (4.8)。 */
    private Long seedOrder(long customerId, String status, String channel) {
        long id = nextId();
        jdbc.update(
            "INSERT INTO t_order (id, tenant_id, order_no, business_type, customer_id, trade_direction, "
                + " incoterms, service_type, order_status, settlement_currency, total_qty, total_weight_kg, "
                + " total_volume_cbm, is_dangerous, is_oversized, created_channel, created_at, updated_at, "
                + " deleted, version) "
                + "VALUES (?, 1, ?, 'OCEAN_FCL', ?, 'EXPORT', 'FOB', 'D2D', ?, 'CNY', 10, 100, 12.5, "
                + " 0, 0, ?, NOW(), NOW(), 0, 1)",
            id, "ORD-IT-" + id, customerId, status, channel);
        jdbc.update(
            "INSERT INTO t_order_cargo (id, tenant_id, order_id, cargo_name_cn, pkg_type, pkg_qty, unit, "
                + " weight_kg, volume_cbm, is_stackable, is_dangerous, created_at, updated_at, deleted, version) "
                + "VALUES (?, 1, ?, '钢材', 'CARTON', 10, 'CTN', 100, 12.5, 1, 0, NOW(), NOW(), 0, 1)",
            nextId(), id);
        jdbc.update(
            "INSERT INTO t_order_service_item (id, tenant_id, order_id, fee_type, fee_name, fee_category, "
                + " calc_basis, qty, unit_price, amount, currency_code, supplier_id, cost_amount, "
                + " is_mandatory, source, created_at, updated_at, deleted, version) "
                + "VALUES (?, 1, ?, 'OCEAN_FREIGHT', '海运费', 'FREIGHT', 'PER_CONTAINER', 1, 1000, 1000, "
                + " 'CNY', 999, 800, 1, 'MANUAL', NOW(), NOW(), 0, 1)",
            nextId(), id);
        return id;
    }

    private String statusOf(long orderId) {
        return jdbc.queryForObject("SELECT order_status FROM t_order WHERE id = ?", String.class, orderId);
    }

    private String login(String username, String password) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Tenant-Id", "1");
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        ResponseEntity<R> resp = rest.exchange(
                "/api/auth/portal/login", HttpMethod.POST, new HttpEntity<>(body, h), R.class);
        assertThat(resp.getStatusCode().value()).as("portal login 应 200 — user=%s", username).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.getBody().getData();
        String token = (String) data.get("token");
        assertThat(token).isNotBlank();
        return token;
    }

    private HttpHeaders portalHeaders(String token) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token);
        h.set("X-Tenant-Id", "1");
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    private ResponseEntity<R> postJson(String path, String body, HttpHeaders h) {
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, h), R.class);
    }

    private ResponseEntity<R> putJson(String path, String body, HttpHeaders h) {
        return rest.exchange(path, HttpMethod.PUT, new HttpEntity<>(body, h), R.class);
    }

    private ResponseEntity<R> getJson(String path, HttpHeaders h) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), R.class);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> dataOf(ResponseEntity<R> resp) {
        assertThat(resp.getBody()).isNotNull();
        return (Map<String, Object>) resp.getBody().getData();
    }

    private String createBody() {
        return "{"
                + "\"businessType\":\"OCEAN_FCL\","
                + "\"tradeDirection\":\"EXPORT\","
                + "\"incoterms\":\"FOB\","
                + "\"serviceType\":\"D2D\","
                + "\"originAddress\":\"上海洋山港\","
                + "\"destAddress\":\"洛杉矶港\","
                + "\"settlementCurrency\":\"CNY\","
                + "\"remark\":\"4.6 门户 IT\","
                + "\"cargo\":[{\"cargoNameCn\":\"钢材\",\"pkgType\":\"CARTON\",\"pkgQty\":10,"
                + "\"unit\":\"CTN\",\"weightKg\":100,\"volumeCbm\":12.5}],"
                + "\"serviceItems\":[{\"feeType\":\"OCEAN_FREIGHT\",\"feeName\":\"海运费\","
                + "\"calcBasis\":\"PER_CONTAINER\",\"qty\":1,\"unitPrice\":1000,\"amount\":1000}]"
                + "}";
    }
}
