package com.lumen.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lumen.common.api.R;
import com.lumen.common.tenant.TenantContext;
import com.lumen.wms.dto.CreateOutboundNoteRequest;
import com.lumen.wms.dto.MoveDtos;
import com.lumen.wms.dto.OutboundLineDto;
import com.lumen.wms.dto.PickWaveDtos;
import com.lumen.wms.dto.StockCountDtos;
import com.lumen.wms.dto.UpdateThresholdConfigRequest;
import com.lumen.wms.service.WmsInventoryService;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.54 — WMS 库内作业 HTTP API IT：admin 登录 → 移库/盘点/波次核心端点 + 无权限负例.
 */
@DisplayName("WMS Operations API IT (4.54)")
class WmsOperationsApiIT extends IntegrationBase {

    private static final long TENANT = 1L;
    private static final long WH = 955001L;
    private static final long LOC_A = 955101L;
    private static final long LOC_B = 955102L;
    private static final long ITEM_1 = 955201L;
    private static final long ITEM_2 = 955202L;
    private static final String SUFFIX = UUID.randomUUID().toString().substring(0, 8);

    @Autowired private ObjectMapper om;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WmsInventoryService inventoryService;

    private String token;
    private long baselineOutboxId;

    @BeforeEach
    void setUp() throws Exception {
        login();
        resetThreshold();
        TenantContext.set(TENANT);
        cleanup();
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM t_event_outbox", Long.class);
        baselineOutboxId = max == null ? 0L : max;
        seedMasterData();
        inventoryService.getOrInit(WH, LOC_A, ITEM_1);
        inventoryService.addQty(WH, LOC_A, ITEM_1, new BigDecimal("50"));
        inventoryService.getOrInit(WH, LOC_B, ITEM_2);
        inventoryService.addQty(WH, LOC_B, ITEM_2, new BigDecimal("20"));
    }

    @AfterEach
    void tearDown() {
        cleanup();
        jdbc.update("DELETE FROM t_event_outbox WHERE id > ?", baselineOutboxId);
        TenantContext.clear();
    }

    @Test
    @DisplayName("移库 API：POST 创建 → GET 列表/详情 → POST execute → 终态再取消 409")
    void moveApiFlow() throws Exception {
        MoveDtos.CreateMoveRequest req = new MoveDtos.CreateMoveRequest();
        req.setWarehouseId(WH);
        req.setReason("API 移库");
        req.setRemark("api-it");
        MoveDtos.MoveLineInput line = new MoveDtos.MoveLineInput();
        line.setItemId(ITEM_1);
        line.setFromLocationId(LOC_A);
        line.setToLocationId(LOC_B);
        line.setQty(new BigDecimal("30"));
        req.setLines(List.of(line));

        JsonNode created = postOk("/api/v1/wms/move-orders", req);
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        assertThat(created.get("moveNo").asText()).startsWith("MV");
        assertThat(created.get("lines")).hasSize(1);
        long id = created.get("id").asLong();

        JsonNode page = getOk("/api/v1/wms/move-orders?warehouseId=" + WH + "&pageNum=1&pageSize=10");
        boolean found = false;
        for (JsonNode rec : page.get("records")) {
            if (rec.get("id").asLong() == id) {
                found = true;
            }
        }
        assertThat(found).as("列表应包含新建移库单").isTrue();

        JsonNode detail = getOk("/api/v1/wms/move-orders/" + id);
        assertThat(detail.get("lines")).hasSize(1);
        assertThat(detail.get("lines").get(0).get("qty").decimalValue()).isEqualByComparingTo("30");

        JsonNode executed = postOk("/api/v1/wms/move-orders/" + id + "/execute", null);
        assertThat(executed.get("status").asText()).isEqualTo("DONE");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("20");
        assertThat(inventoryService.get(WH, LOC_B, ITEM_1).getQty()).isEqualByComparingTo("30");

        ResponseEntity<String> cancelResp = rest.exchange(
                "/api/v1/wms/move-orders/" + id + "/cancel",
                HttpMethod.POST, new HttpEntity<>("", authHeaders()), String.class);
        assertThat(cancelResp.getStatusCode().value())
                .as("DONE 再取消应为 409: %s", cancelResp.getBody())
                .isEqualTo(409);
    }

    @Test
    @DisplayName("盘点 API：创建 → start → GET 详情 → PUT 录数 → submit → adjust")
    void stockCountApiFlow() throws Exception {
        StockCountDtos.CreateStockCountRequest req = new StockCountDtos.CreateStockCountRequest();
        req.setWarehouseId(WH);
        req.setScopeLocationId(LOC_A);
        req.setScopeItemId(ITEM_1);
        req.setRemark("API 盘点");

        JsonNode created = postOk("/api/v1/wms/stock-counts", req);
        assertThat(created.get("status").asText()).isEqualTo("DRAFT");
        long id = created.get("id").asLong();

        JsonNode started = postOk("/api/v1/wms/stock-counts/" + id + "/start", null);
        assertThat(started.get("status").asText()).isEqualTo("COUNTING");
        assertThat(started.get("lines")).hasSize(1);
        assertThat(started.get("lines").get(0).get("bookQty").decimalValue()).isEqualByComparingTo("50");

        JsonNode detail = getOk("/api/v1/wms/stock-counts/" + id);
        assertThat(detail.get("lines")).hasSize(1);
        long lineId = detail.get("lines").get(0).get("id").asLong();

        StockCountDtos.UpdateCountLineRequest upd = new StockCountDtos.UpdateCountLineRequest();
        upd.setActualQty(new BigDecimal("48"));
        upd.setRemark("少 2 件");
        JsonNode updated = putOk("/api/v1/wms/stock-counts/" + id + "/lines/" + lineId, upd);
        assertThat(updated.get("lines").get(0).get("actualQty").decimalValue())
                .isEqualByComparingTo("48");

        JsonNode submitted = postOk("/api/v1/wms/stock-counts/" + id + "/submit", null);
        assertThat(submitted.get("status").asText()).isEqualTo("SUBMITTED");
        assertThat(submitted.get("lines").get(0).get("diffQty").decimalValue())
                .isEqualByComparingTo("-2");

        JsonNode adjusted = postOk("/api/v1/wms/stock-counts/" + id + "/adjust", null);
        assertThat(adjusted.get("status").asText()).isEqualTo("ADJUSTED");
        assertThat(inventoryService.get(WH, LOC_A, ITEM_1).getQty()).isEqualByComparingTo("48");
    }

    @Test
    @DisplayName("波次 API：PICKING 出库单 → POST 创建 → GET 详情 → POST 任务拣货 → COMPLETED")
    void pickWaveApiFlow() throws Exception {
        // 建 PICKING 出库单（阈值 0 → submit 直进 PICKING）
        CreateOutboundNoteRequest nreq = new CreateOutboundNoteRequest();
        nreq.setNo("OUT-API-W-" + SUFFIX);
        nreq.setCustomerId(999L);
        nreq.setWarehouseId(WH);
        OutboundLineDto nline = new OutboundLineDto();
        nline.setItemId(ITEM_2);
        nline.setQty(new BigDecimal("6"));
        nline.setSourceLocationId(LOC_B);
        nreq.setLines(List.of(nline));
        JsonNode note = postOk("/api/v1/wms/outbound-notes", nreq);
        long noteId = note.get("id").asLong();
        postOk("/api/v1/wms/outbound-notes/" + noteId + "/submit", null);

        PickWaveDtos.CreateWaveRequest wreq = new PickWaveDtos.CreateWaveRequest();
        wreq.setWarehouseId(WH);
        wreq.setNoteIds(List.of(noteId));
        wreq.setRemark("API 波次");
        JsonNode wave = postOk("/api/v1/wms/pick-waves", wreq);
        assertThat(wave.get("status").asText()).isEqualTo("PENDING");
        assertThat(wave.get("taskCount").asInt()).isEqualTo(1);
        assertThat(wave.get("tasks")).hasSize(1);
        long waveId = wave.get("id").asLong();
        long taskId = wave.get("tasks").get(0).get("id").asLong();

        JsonNode detail = getOk("/api/v1/wms/pick-waves/" + waveId);
        assertThat(detail.get("tasks")).hasSize(1);
        assertThat(detail.get("tasks").get(0).get("qty").decimalValue()).isEqualByComparingTo("6");

        PickWaveDtos.PickTaskRequest preq = new PickWaveDtos.PickTaskRequest();
        preq.setQty(new BigDecimal("6"));
        JsonNode picked = postOk("/api/v1/wms/pick-waves/" + waveId + "/tasks/" + taskId + "/pick", preq);
        assertThat(picked.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(picked.get("tasks").get(0).get("status").asText()).isEqualTo("PICKED");
        assertThat(picked.get("tasks").get(0).get("pickedQty").decimalValue())
                .isEqualByComparingTo("6");
    }

    @Test
    @DisplayName("无 token 访问库内作业端点返回 401")
    void unauthenticatedRequestsRejected() {
        HttpHeaders noAuth = new HttpHeaders();
        noAuth.setContentType(MediaType.APPLICATION_JSON);
        for (String path : List.of("/api/v1/wms/move-orders",
                "/api/v1/wms/stock-counts",
                "/api/v1/wms/pick-waves")) {
            ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                    new HttpEntity<>(noAuth), String.class);
            assertThat(resp.getStatusCode().value()).as("GET %s 无 token", path).isEqualTo(401);
        }
        ResponseEntity<String> postResp = rest.exchange("/api/v1/wms/move-orders", HttpMethod.POST,
                new HttpEntity<>("{}", noAuth), String.class);
        assertThat(postResp.getStatusCode().value()).isEqualTo(401);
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
    }

    private HttpHeaders authHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return h;
    }

    private void resetThreshold() {
        ResponseEntity<R> getResp = rest.exchange("/api/v1/wms/threshold", HttpMethod.GET,
                new HttpEntity<>(authHeaders()), R.class);
        assertThat(getResp.getStatusCode().value()).isEqualTo(200);
        UpdateThresholdConfigRequest th = new UpdateThresholdConfigRequest();
        th.setInbAmountThreshold(BigDecimal.ZERO);
        th.setInbQtyThreshold(BigDecimal.ZERO);
        th.setOutAmountThreshold(BigDecimal.ZERO);
        th.setOutQtyThreshold(BigDecimal.ZERO);
        th.setAdjAmountThreshold(BigDecimal.ZERO);
        th.setAdjQtyThreshold(BigDecimal.ZERO);
        th.setApprovalRequiredWhenExceed(1);
        ResponseEntity<R> putResp = rest.exchange("/api/v1/wms/threshold", HttpMethod.PUT,
                new HttpEntity<>(th, authHeaders()), R.class);
        assertThat(putResp.getStatusCode().value()).isEqualTo(200);
    }

    private JsonNode getOk(String path) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.GET,
                new HttpEntity<>(authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode postOk(String path, Object body) throws Exception {
        String raw = body == null ? "" : om.writeValueAsString(body);
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.POST,
                new HttpEntity<>(raw, authHeaders()), String.class);
        return expectOk(path, resp);
    }

    private JsonNode putOk(String path, Object body) throws Exception {
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.PUT,
                new HttpEntity<>(om.writeValueAsString(body), authHeaders()), String.class);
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

    private void seedMasterData() {
        jdbc.update("INSERT INTO wms_warehouse (id, tenant_id, code, name, type, status) VALUES (?,?,?,?,?,?)",
                WH, TENANT, "WH-WMSOP-API", "WMS Op API Warehouse", "SELF", "ACTIVE");
        jdbc.update("INSERT INTO wms_location (id, tenant_id, warehouse_id, code, status) VALUES (?,?,?,?,?)",
                LOC_A, TENANT, WH, "LOC-A", "ACTIVE");
        jdbc.update("INSERT INTO wms_location (id, tenant_id, warehouse_id, code, status) VALUES (?,?,?,?,?)",
                LOC_B, TENANT, WH, "LOC-B", "ACTIVE");
        jdbc.update("INSERT INTO wms_item (id, tenant_id, sku, name, uom) VALUES (?,?,?,?,?)",
                ITEM_1, TENANT, "SKU-WMSOP-API-1", "IT Item 1", "PCS");
        jdbc.update("INSERT INTO wms_item (id, tenant_id, sku, name, uom) VALUES (?,?,?,?,?)",
                ITEM_2, TENANT, "SKU-WMSOP-API-2", "IT Item 2", "PCS");
    }

    private void cleanup() {
        jdbc.update("DELETE FROM wms_pick_task WHERE wave_id IN "
                + "(SELECT id FROM wms_pick_wave WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_pick_wave WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_move_line WHERE move_id IN "
                + "(SELECT id FROM wms_move_order WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_move_order WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_stock_count_line WHERE count_id IN "
                + "(SELECT id FROM wms_stock_count WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_stock_count WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_outbound_line WHERE note_id IN "
                + "(SELECT id FROM wms_outbound_note WHERE warehouse_id=?)", WH);
        jdbc.update("DELETE FROM wms_outbound_note WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_inventory WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_location WHERE warehouse_id=?", WH);
        jdbc.update("DELETE FROM wms_item WHERE id IN (?,?)", ITEM_1, ITEM_2);
        jdbc.update("DELETE FROM wms_warehouse WHERE id=?", WH);
    }
}
