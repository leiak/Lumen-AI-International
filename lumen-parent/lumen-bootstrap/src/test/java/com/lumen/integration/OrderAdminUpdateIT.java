package com.lumen.integration;

import com.lumen.common.api.R;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.7 — 管理端**编辑**委托单的 IT。
 *
 * <p>锁两件事:
 *
 * <ol>
 *   <li><b>body 不带 {@code customerId} → 200, 归属不变</b> ——
 *       4.7 拆出了 {@code com.lumen.order.dto.UpdateOrderRequest} (编辑请求里
 *       <b>没有</b> {@code customerId}), 客户归属以库里原值为准。</li>
 *   <li><b>body 里还带着 {@code customerId} (老前端) → 200, 不改归属</b> ——
 *       未知字段的处理**不能**只靠 {@code DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES}
 *       的框架默认值 (Spring Boot 默认关) —— 哪天某个模块把全局配置翻成 fail-on-unknown,
 *       现网版本的老前端编辑就会直接 400。
 *       <b>但这条 IT 守的是「行为」, 不是「注解本身」</b> —— 本应用没有自定义
 *       {@code ObjectMapper} bean、也没开 {@code FAIL_ON_UNKNOWN_PROPERTIES}, 所以 mapper
 *       默认就忽略未知字段: 今天把 {@code @JsonIgnoreProperties(ignoreUnknown = true)}
 *       删掉, 这两条 IT **仍然全绿**。它拦住的是「哪天全局配置被翻成 fail-on-unknown」;
 *       而 {@code @JsonIgnoreProperties} 的价值在于把这个兼容承诺从「靠框架默认值碰运气」
 *       变成「写死在类型上」 —— 它是承诺的**载体**, 不是这条 IT 的断言对象。</li>
 * </ol>
 *
 * <p>body 构造复用基类的 {@code createOrderBody()} —— 它第一段就是
 * {@code "customerId":<id>,}, 去掉那一段就是「不带 customerId」的编辑 body。
 */
@DisplayName("OrderAdminUpdateIT: 管理端编辑委托单")
class OrderAdminUpdateIT extends OrderAdminFixtureBase {

    @Test
    @DisplayName("PUT: body 不带 customerId → 200, 归属不变")
    void update_withoutCustomerId_ok() {
        String h = loginAdmin();
        Long id = orderIdOf(adminPost("/api/v1/orders", createOrderBody(), adminHeaders(h)));

        // createOrderBody() 的第一段就是 "customerId":<id>, —— 去掉它
        String body = createOrderBody().replace("\"customerId\":" + customerId + ",", "");
        ResponseEntity<R> resp = adminPut("/api/v1/orders/" + id, body, adminHeaders(h));

        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isZero();
        assertThat(jdbc.queryForObject("select customer_id from t_order where id = ?",
                Long.class, id)).isEqualTo(customerId);
    }

    @Test
    @DisplayName("PUT: body 里还带着 customerId (老前端) → 200, 不改归属 —— 未知字段不许把接口打挂")
    void update_withLegacyCustomerId_stillOk() {
        String h = loginAdmin();
        Long id = orderIdOf(adminPost("/api/v1/orders", createOrderBody(), adminHeaders(h)));

        ResponseEntity<R> resp = adminPut("/api/v1/orders/" + id, createOrderBody(), adminHeaders(h));

        assertThat(resp.getStatusCode().value())
                .as("老前端的 body 带 customerId, 接口不许 400")
                .isEqualTo(200);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isZero();
        assertThat(jdbc.queryForObject("select customer_id from t_order where id = ?",
                Long.class, id)).isEqualTo(customerId);
    }
}
