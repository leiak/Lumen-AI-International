package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.api.R;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.59 — 管理端提单 BL / 补料 SI / 集装箱 API IT：
 * 三个按订舱列表端点（`/bookings/{id}/bls|sis|containers`）、创建与状态动作链路、列表字段完整、
 * 业务前置（BL submit 需 CONFIRMED SI、Container gate_in 需 CONFIRMED BL）、无 token 401。
 */
@DisplayName("Booking Document API IT (4.59)")
class BookingDocumentApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long BOOKING_ID = 996_101L;
    private static final String RUN = UUID.randomUUID().toString().substring(0, 8);
    private static final String BOOKING_NO = "BK-459-" + RUN;
    private static final String CONTAINER_NO =
            "MSKU" + String.format("%07d", Math.abs(RUN.hashCode()) % 10_000_000);

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;

    private String token;
    private long baselineOutboxId;

    @BeforeEach
    void setUp() throws Exception {
        login();
        cleanup();
        jdbc.update("INSERT INTO t_booking (id, tenant_id, booking_no, order_id, booking_status, "
                        + "booking_channel, request_id, gateway_attempts, version) "
                        + "VALUES (?, 1, ?, 1, 'CONFIRMED', 'EMAIL', ?, 0, 0)",
                BOOKING_ID, BOOKING_NO, "REQ-459-" + RUN);
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
    }

    @Test
    @DisplayName("空订舱：三个列表端点返回空数组")
    void emptyLists() throws Exception {
        for (String path : new String[]{"/bls", "/sis", "/containers"}) {
            JsonNode data = getOk("/api/v1/bookings/" + BOOKING_ID + path);
            assertThat(data.isArray()).as(path + " 应为数组").isTrue();
            assertThat(data.size()).as(path + " 应为空").isZero();
        }
    }

    @Test
    @DisplayName("SI → BL → Container 全链路：创建、动作推进、列表字段完整（含 4.59 追加字段）")
    void documentFlow() throws Exception {
        // 1) SI：创建 → 提交 → 确认
        JsonNode si = postOk("/api/v1/bookings/" + BOOKING_ID + "/si",
                "{\"vgmWeightKg\":20000,\"vgmMethod\":\"WEIGH\",\"vgmCertNo\":\"VGM-459-" + RUN
                        + "\",\"amsNo\":\"AMS1\",\"isDangerous\":false}");
        long siId = si.get("id").asLong();
        assertThat(si.get("siStatus").asText()).isEqualTo("DRAFT");
        assertThat(si.get("siNo").asText()).isNotBlank();

        JsonNode siSubmitted = postOk("/api/v1/si/" + siId + "/submit", "");
        assertThat(siSubmitted.get("siStatus").asText()).isEqualTo("SUBMITTED");
        JsonNode siConfirmed = postOk("/api/v1/si/" + siId + "/confirm", "");
        assertThat(siConfirmed.get("siStatus").asText()).isEqualTo("CONFIRMED");
        assertThat(siConfirmed.get("vgmCertNo").asText()).isEqualTo("VGM-459-" + RUN);

        // 2) BL：创建 → 提交复核 → 确认（submit 需存在 CONFIRMED 的 SI）
        String blBody = "{\"blType\":\"ORIGINAL\",\"releaseType\":\"ORIGINAL\",\"freightTerm\":\"PREPAID\","
                + "\"originalCopies\":3,\"marksAndNos\":\"N/M\",\"cargoDesc\":\"服装\",\"totalPkgs\":10,"
                + "\"totalWeight\":20000,\"totalVolume\":60,\"cargo\":[{\"marks\":\"M\",\"cargoDesc\":\"服装\","
                + "\"pkgs\":10,\"pkgType\":\"CTN\",\"weightKg\":20000,\"volumeCbm\":60,"
                + "\"hsCode\":\"8471300000\",\"cargoValue\":1000,\"currencyCode\":\"USD\"}]}";
        JsonNode bl = postOk("/api/v1/bookings/" + BOOKING_ID + "/bl", blBody);
        long blId = bl.get("id").asLong();
        assertThat(bl.get("blStatus").asText()).isEqualTo("DRAFT");
        assertThat(bl.get("blNo").asText()).isNotBlank();

        assertThat(postOk("/api/v1/bl/" + blId + "/submit", "").get("blStatus").asText())
                .isEqualTo("PENDING_CONFIRM");
        assertThat(postOk("/api/v1/bl/" + blId + "/confirm", "").get("blStatus").asText())
                .isEqualTo("CONFIRMED");

        // 3) Container：登记（关联 BL）→ 9 个节点推进到 SIGNED（gate_in 需 BL CONFIRMED）
        JsonNode container = postOk("/api/v1/bookings/" + BOOKING_ID + "/containers",
                "{\"containerNo\":\"" + CONTAINER_NO + "\",\"blId\":" + blId
                        + ",\"containerTypeCode\":\"40HC\",\"sealNo\":\"S1\",\"carrierId\":21,"
                        + "\"vesselName\":\"EVER GIVEN\",\"voyageNo\":\"001E\","
                        + "\"etd\":\"2026-12-25\",\"eta\":\"2027-01-08\"}");
        long containerId = container.get("id").asLong();
        assertThat(container.get("currentStatus").asText()).isEqualTo("PRE_PICKUP");

        JsonNode last = container;
        for (String action : new String[]{"pick", "stuff", "gate_in", "load", "depart",
                "discharge", "deliver_out", "dispatch", "sign"}) {
            last = postOk("/api/v1/containers/" + containerId + "/transition",
                    "{\"action\":\"" + action + "\"}");
        }
        assertThat(last.get("currentStatus").asText()).isEqualTo("SIGNED");

        // 4) BL 签发 → 作废
        JsonNode issued = postOk("/api/v1/bl/" + blId + "/issue", "{\"issueDate\":\"2026-12-31\"}");
        assertThat(issued.get("blStatus").asText()).isEqualTo("ISSUED");
        assertThat(issued.get("issueDate").asText()).isEqualTo("2026-12-31");
        JsonNode voided = postOk("/api/v1/bl/" + blId + "/void", "{\"reason\":\"测试作废\"}");
        assertThat(voided.get("blStatus").asText()).isEqualTo("VOIDED");

        // 5) 列表断言：SI
        JsonNode sis = getOk("/api/v1/bookings/" + BOOKING_ID + "/sis");
        assertThat(sis.size()).isEqualTo(1);
        JsonNode siRow = sis.get(0);
        assertThat(siRow.get("siNo").asText()).isNotBlank();
        assertThat(siRow.get("siStatus").asText()).isEqualTo("CONFIRMED");
        assertThat(siRow.get("vgmWeightKg").asDouble()).isEqualTo(20000.0);
        assertThat(siRow.get("vgmMethod").asText()).isEqualTo("WEIGH");
        assertThat(siRow.get("vgmCertNo").asText()).isEqualTo("VGM-459-" + RUN);
        assertThat(siRow.get("amsNo").asText()).isEqualTo("AMS1");
        assertThat(siRow.get("submitAt").isNull()).isFalse();
        assertThat(siRow.get("confirmAt").isNull()).isFalse();

        // 6) 列表断言：BL（4.59 追加字段 + cargo 追加字段）
        JsonNode bls = getOk("/api/v1/bookings/" + BOOKING_ID + "/bls");
        assertThat(bls.size()).isEqualTo(1);
        JsonNode blRow = bls.get(0);
        assertThat(blRow.get("id").asLong()).isEqualTo(blId);
        assertThat(blRow.get("blNo").asText()).isNotBlank();
        assertThat(blRow.get("blStatus").asText()).isEqualTo("VOIDED");
        assertThat(blRow.get("blType").asText()).isEqualTo("ORIGINAL");
        assertThat(blRow.get("releaseType").asText()).isEqualTo("ORIGINAL");
        assertThat(blRow.get("freightTerm").asText()).isEqualTo("PREPAID");
        assertThat(blRow.get("originalCopies").asInt()).isEqualTo(3);
        assertThat(blRow.get("totalPkgs").asDouble()).isEqualTo(10.0);
        assertThat(blRow.get("totalWeight").asDouble()).isEqualTo(20000.0);
        assertThat(blRow.get("totalVolume").asDouble()).isEqualTo(60.0);
        assertThat(blRow.get("marksAndNos").asText()).isEqualTo("N/M");
        assertThat(blRow.get("cargoDesc").asText()).isEqualTo("服装");
        assertThat(blRow.get("amendFee").asDouble()).isEqualTo(0.0);
        assertThat(blRow.get("issueDate").asText()).isEqualTo("2026-12-31");
        assertThat(blRow.get("cargo").size()).isEqualTo(1);
        JsonNode cargo = blRow.get("cargo").get(0);
        assertThat(cargo.get("pkgType").asText()).isEqualTo("CTN");
        assertThat(cargo.get("weightKg").asDouble()).isEqualTo(20000.0);
        assertThat(cargo.get("volumeCbm").asDouble()).isEqualTo(60.0);
        assertThat(cargo.get("cargoValue").asDouble()).isEqualTo(1000.0);
        assertThat(cargo.get("currencyCode").asText()).isEqualTo("USD");

        // 7) 列表断言：Container（4.59 追加字段 + 节点时间）
        JsonNode containers = getOk("/api/v1/bookings/" + BOOKING_ID + "/containers");
        assertThat(containers.size()).isEqualTo(1);
        JsonNode cRow = containers.get(0);
        assertThat(cRow.get("id").asLong()).isEqualTo(containerId);
        assertThat(cRow.get("containerNo").asText()).isEqualTo(CONTAINER_NO);
        assertThat(cRow.get("blId").asLong()).isEqualTo(blId);
        assertThat(cRow.get("currentStatus").asText()).isEqualTo("SIGNED");
        assertThat(cRow.get("containerTypeCode").asText()).isEqualTo("40HC");
        assertThat(cRow.get("sealNo").asText()).isEqualTo("S1");
        assertThat(cRow.get("carrierId").asLong()).isEqualTo(21L);
        assertThat(cRow.get("vesselName").asText()).isEqualTo("EVER GIVEN");
        assertThat(cRow.get("voyageNo").asText()).isEqualTo("001E");
        assertThat(cRow.get("etd").asText()).isEqualTo("2026-12-25");
        assertThat(cRow.get("eta").asText()).isEqualTo("2027-01-08");
        assertThat(cRow.get("gateInAt").isNull()).isFalse();
        assertThat(cRow.get("loadedAt").isNull()).isFalse();
        assertThat(cRow.get("dischargedAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("业务前置：BL 无 CONFIRMED SI 提交 422/25009；Container 无确认 BL 进港 422/25009；异常动作到 EXCEPTION")
    void businessGuards() throws Exception {
        // BL 无 CONFIRMED SI → submit 422 / 25009
        JsonNode bl = postOk("/api/v1/bookings/" + BOOKING_ID + "/bl", "{\"blType\":\"ORIGINAL\"}");
        long blId = bl.get("id").asLong();
        ResponseEntity<String> submitResp = rest.exchange("/api/v1/bl/" + blId + "/submit",
                HttpMethod.POST, new HttpEntity<>("", authHeaders()), String.class);
        assertThat(submitResp.getStatusCode().value()).isEqualTo(422);
        assertThat(om.readTree(submitResp.getBody()).get("code").asInt()).isEqualTo(25009);

        // Container 无 blId → pick → stuff → gate_in 422 / 25009
        JsonNode container = postOk("/api/v1/bookings/" + BOOKING_ID + "/containers",
                "{\"containerNo\":\"" + CONTAINER_NO + "\",\"containerTypeCode\":\"20GP\"}");
        long cid = container.get("id").asLong();
        assertThat(container.get("currentStatus").asText()).isEqualTo("PRE_PICKUP");
        postOk("/api/v1/containers/" + cid + "/transition", "{\"action\":\"pick\"}");
        postOk("/api/v1/containers/" + cid + "/transition", "{\"action\":\"stuff\"}");
        ResponseEntity<String> gateResp = rest.exchange("/api/v1/containers/" + cid + "/transition",
                HttpMethod.POST, new HttpEntity<>("{\"action\":\"gate_in\"}", authHeaders()), String.class);
        assertThat(gateResp.getStatusCode().value()).isEqualTo(422);
        assertThat(om.readTree(gateResp.getBody()).get("code").asInt()).isEqualTo(25009);

        // 异常动作（带原因）→ EXCEPTION
        JsonNode ex = postOk("/api/v1/containers/" + cid + "/transition",
                "{\"action\":\"exception\",\"reason\":\"柜损\"}");
        assertThat(ex.get("currentStatus").asText()).isEqualTo("EXCEPTION");
    }

    @Test
    @DisplayName("无 token 访问三个列表端点均 401")
    void unauthenticated401() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        for (String path : new String[]{"/api/v1/bookings/" + BOOKING_ID + "/bls",
                "/api/v1/bookings/" + BOOKING_ID + "/sis",
                "/api/v1/bookings/" + BOOKING_ID + "/containers"}) {
            ResponseEntity<String> r = rest.exchange(path, HttpMethod.GET,
                    new HttpEntity<>(noAuth), String.class);
            assertThat(r.getStatusCode().value()).as(path).isEqualTo(401);
        }
    }

    // ---------------------------------------------------------------- helpers

    private void login() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        String loginBody = "{\"tenantId\":1,\"username\":\"admin\",\"password\":\"admin123\"}";
        @SuppressWarnings("unchecked")
        ResponseEntity<R> resp = rest.exchange("/api/v1/auth/login", HttpMethod.POST,
                new HttpEntity<>(loginBody, h), R.class);
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.getBody().getData();
        token = (String) data.get("accessToken");
        assertThat(token).isNotBlank();
    }

    private HttpHeaders authHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return h;
    }

    private JsonNode getOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode postOk(String path, String body) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(body, authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode expectOk(String path, ResponseEntity<String> resp) throws Exception {
        assertThat(resp.getStatusCode().value())
                .as("%s 应 200，实际响应: %s", path, resp.getBody())
                .isEqualTo(200);
        JsonNode root = om.readTree(resp.getBody());
        assertThat(root.get("code").asInt()).as("%s 响应 code", path).isZero();
        return root.get("data");
    }

    private void cleanup() {
        jdbc.update("DELETE FROM t_bl_cargo WHERE bl_id IN "
                + "(SELECT id FROM t_bill_of_lading WHERE booking_id=?)", BOOKING_ID);
        jdbc.update("DELETE FROM t_bill_of_lading WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_container WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_shipping_instruction WHERE booking_id=?", BOOKING_ID);
        jdbc.update("DELETE FROM t_booking WHERE id=?", BOOKING_ID);
    }
}
