package com.lumen.integration;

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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4.48 供应商门户端到端 IT：真实 HTTP 登录 → aud=supplier token → 只读端点 →
 * 跨供应商隔离 / audience 不匹配拒绝。
 */
@DisplayName("SupplierPortal Wiring IT (4.48)")
@SuppressWarnings({"unchecked", "rawtypes"})
class SupplierPortalWiringIT extends IntegrationBase {

    private static final AtomicLong FIXTURE_ID = new AtomicLong(960_000L);
    private static final long TENANT = 1L;

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BCryptPasswordEncoder passwordEncoder;

    private long userId;
    private long supplierA;
    private long supplierB;
    private long contractA;
    private long contractB;
    private final Set<Long> createdUserIds = new HashSet<>();
    private final Set<Long> createdSupplierIds = new HashSet<>();
    private final Set<Long> createdLinkIds = new HashSet<>();
    private final Set<Long> createdUserRoleIds = new HashSet<>();

    @BeforeEach
    void setUp() {
        userId = nextId();
        seedUser(userId, "supplier_user_448", "supplier-pass");
        bindRole(userId, 19L); // supplier role V60

        supplierA = nextId();
        supplierB = nextId();
        seedSupplier(supplierA, "SUP-A-448", "供应商甲");
        seedSupplier(supplierB, "SUP-B-448", "供应商乙");
        bindLink(userId, supplierA, 1);
        bindLink(userId, supplierB, 0);

        contractA = nextId();
        contractB = nextId();
        seedContract(contractA, "CT-A-448", supplierA);
        seedContract(contractB, "CT-B-448", supplierB);
    }

    @AfterEach
    void tearDown() {
        for (long id : createdUserRoleIds) jdbc.update("DELETE FROM sys_user_role WHERE id=?", id);
        for (long id : createdLinkIds) jdbc.update("DELETE FROM t_supplier_user_link WHERE id=?", id);
        for (long id : createdUserIds) jdbc.update("DELETE FROM sys_user WHERE id=?", id);
        for (long id : createdSupplierIds) {
            jdbc.update("DELETE FROM t_purchase_contract WHERE supplier_id=?", id);
            jdbc.update("DELETE FROM t_purchase_supplier WHERE id=?", id);
        }
    }

    @Test
    @DisplayName("多供应商登录返 choices → select-supplier 签发 aud=supplier token → 只读端点可见本供应商")
    void loginSelectAndReadOwnData() {
        String loginBody = "{\"username\":\"supplier_user_448\",\"password\":\"supplier-pass\"}";
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<R> loginResp = rest.exchange("/api/auth/supplier/login", HttpMethod.POST,
                new HttpEntity<>(loginBody, h), R.class);
        assertThat(loginResp.getStatusCode().value()).isEqualTo(200);
        assertThat(loginResp.getBody().getCode()).isEqualTo(0);
        Map<String, Object> loginData = (Map<String, Object>) loginResp.getBody().getData();
        assertThat(loginData.get("token")).isNull();
        List<Map<String, Object>> choices = (List<Map<String, Object>>) loginData.get("choices");
        assertThat(choices).hasSize(2);

        String selectBody = "{\"userId\":" + userId + ",\"supplierId\":" + supplierA + "}";
        ResponseEntity<R> selectResp = rest.exchange("/api/auth/supplier/select-supplier", HttpMethod.POST,
                new HttpEntity<>(selectBody, h), R.class);
        assertThat(selectResp.getBody().getCode()).isEqualTo(0);
        Map<String, Object> selectData = (Map<String, Object>) selectResp.getBody().getData();
        String token = (String) selectData.get("token");
        assertThat(token).isNotBlank();
        assertThat(parseAudience(token)).isEqualTo("supplier");

        HttpHeaders authH = new HttpHeaders();
        authH.setBearerAuth(token);
        ResponseEntity<R> contractsResp = rest.exchange("/api/supplier/contracts", HttpMethod.GET,
                new HttpEntity<>(authH), R.class);
        assertThat(contractsResp.getStatusCode().value()).isEqualTo(200);
        List<Map<String, Object>> contracts = (List<Map<String, Object>>) contractsResp.getBody().getData();
        assertThat(contracts).extracting(c -> ((Number) c.get("supplierId")).longValue())
                .containsExactly(supplierA);
    }

    @Test
    @DisplayName("跨供应商详情返回 404（supplierId 二次校验）")
    void crossSupplierDetailRejected() {
        String token = loginWithSupplier(supplierA);
        HttpHeaders authH = new HttpHeaders();
        authH.setBearerAuth(token);

        ResponseEntity<R> resp = rest.exchange("/api/supplier/contracts/" + contractB, HttpMethod.GET,
                new HttpEntity<>(authH), R.class);
        assertThat(resp.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    @DisplayName("admin token 访问 supplier 端点返回 401 audience mismatch")
    void adminTokenRejected() {
        HttpHeaders loginH = new HttpHeaders();
        loginH.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<R> adminLogin = rest.exchange("/api/v1/auth/login", HttpMethod.POST,
                new HttpEntity<>("{\"tenantId\":1,\"username\":\"admin\",\"password\":\"admin123\"}", loginH), R.class);
        String adminToken = (String) ((Map<String, Object>) adminLogin.getBody().getData()).get("accessToken");

        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(adminToken);
        ResponseEntity<R> resp = rest.exchange("/api/supplier/contracts", HttpMethod.GET,
                new HttpEntity<>(h), R.class);
        assertThat(resp.getStatusCode().value()).isEqualTo(401);
    }

    // ==================== helpers ====================

    private String loginWithSupplier(long supplierId) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"userId\":" + userId + ",\"supplierId\":" + supplierId + "}";
        ResponseEntity<R> resp = rest.exchange("/api/auth/supplier/select-supplier", HttpMethod.POST,
                new HttpEntity<>(body, h), R.class);
        Map<String, Object> data = (Map<String, Object>) resp.getBody().getData();
        return (String) data.get("token");
    }

    private void seedUser(long id, String username, String rawPassword) {
        jdbc.update("INSERT INTO sys_user (id,tenant_id,username,password_hash,real_name,status,version,deleted,created_at,updated_at) "
                        + "VALUES (?,1,?,?,?,1,0,0,NOW(),NOW())",
                id, username, passwordEncoder.encode(rawPassword), "供应商联系人");
        createdUserIds.add(id);
    }

    private void bindRole(long uid, long roleId) {
        long pk = nextId();
        jdbc.update("INSERT INTO sys_user_role (id,user_id,role_id,tenant_id,created_at) VALUES (?,?,?,1,NOW())",
                pk, uid, roleId);
        createdUserRoleIds.add(pk);
    }

    private void seedSupplier(long id, String no, String name) {
        jdbc.update("INSERT INTO t_purchase_supplier (id,tenant_id,supplier_no,name,supplier_status,version,deleted,created_at,updated_at) "
                        + "VALUES (?,1,?,?,'ACTIVE',1,0,NOW(),NOW())", id, no, name);
        createdSupplierIds.add(id);
    }

    private void bindLink(long uid, long sid, int primary) {
        long pk = nextId();
        jdbc.update("INSERT INTO t_supplier_user_link (id,tenant_id,user_id,supplier_id,is_primary,deleted,version,created_at,updated_at) "
                        + "VALUES (?,1,?,?,?,0,1,NOW(),NOW())", pk, uid, sid, primary);
        createdLinkIds.add(pk);
    }

    private void seedContract(long id, String no, long sid) {
        jdbc.update("INSERT INTO t_purchase_contract (id,tenant_id,contract_no,supplier_id,contract_amount,currency_code,valid_from,valid_to,contract_status,version,deleted,created_at,updated_at) "
                        + "VALUES (?,1,?,?,100.0000,'CNY','2026-01-01','2026-12-31','ACTIVE',1,0,NOW(),NOW())",
                id, no, sid);
    }

    private static long nextId() {
        return FIXTURE_ID.incrementAndGet();
    }

    /** 解 JWT payload 的 aud claim（base64url，不校验签名）。 */
    private static String parseAudience(String token) {
        try {
            String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));
            Object aud = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(payload, Map.class).get("aud");
            if (aud instanceof List<?> list && !list.isEmpty()) return String.valueOf(list.get(0));
            return String.valueOf(aud);
        } catch (Exception e) {
            throw new IllegalStateException("parse audience failed", e);
        }
    }
}
