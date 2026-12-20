package com.lumen.procurement.security;

import com.lumen.common.exception.AuthException;
import com.lumen.common.security.JwtUtil;
import com.lumen.procurement.dto.SupplierPortalDtos;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.mapper.SupplierUserLinkMapper;
import com.lumen.rbac.entity.SysUser;
import com.lumen.rbac.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.48 供应商门户认证服务单测：登录/选择/越权/token 契约. */
@ExtendWith(MockitoExtension.class)
class SupplierPortalAuthServiceTest {

    private static final long TENANT = 1L;

    @Mock SysUserMapper userMapper;
    @Mock SupplierUserLinkMapper linkMapper;
    @Mock PurchaseSupplierMapper supplierMapper;
    @Mock PasswordEncoder passwordEncoder;
    @Mock JwtUtil jwtUtil;

    @InjectMocks SupplierPortalAuthService service;

    private SysUser user;

    @BeforeEach
    void setUp() {
        user = new SysUser();
        user.setId(42L);
        user.setUsername("supplier_a");
        user.setPasswordHash("hash");
        user.setRealName("供应商A联系人");
    }

    @Test
    @DisplayName("单供应商：登录直接签发 aud=supplier 且含 active_supplier_id 的 token")
    void login_singleSupplier_issuesSupplierToken() {
        when(userMapper.selectByUsernameAndTenant(TENANT, "supplier_a")).thenReturn(user);
        when(passwordEncoder.matches("pwd", "hash")).thenReturn(true);
        when(linkMapper.hasSupplierRole(42L)).thenReturn(true);
        when(linkMapper.listSupplierIdsForUser(42L)).thenReturn(List.of(7L));
        when(jwtUtil.issueToken(eq(42L), eq(TENANT), anyList(), anyList(), any(Map.class), eq("supplier")))
                .thenReturn("token-abc");

        SupplierPortalDtos.LoginResponse res = service.login(new SupplierPortalDtos.LoginRequest("supplier_a", "pwd"));

        assertThat(res.token()).isEqualTo("token-abc");
        assertThat(res.activeSupplierId()).isEqualTo(7L);
        assertThat(res.choices()).isNull();
        var extras = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(jwtUtil).issueToken(eq(42L), eq(TENANT), anyList(), anyList(), extras.capture(), eq("supplier"));
        assertThat(extras.getValue()).containsEntry("active_supplier_id", 7L);
    }

    @Test
    @DisplayName("多供应商：登录返回 choices 不签发 token")
    void login_multiSupplier_returnsChoices() {
        when(userMapper.selectByUsernameAndTenant(TENANT, "supplier_a")).thenReturn(user);
        when(passwordEncoder.matches("pwd", "hash")).thenReturn(true);
        when(linkMapper.hasSupplierRole(42L)).thenReturn(true);
        when(linkMapper.listSupplierIdsForUser(42L)).thenReturn(List.of(7L, 8L));
        PurchaseSupplier s7 = supplier(7L, "SUP001", "供应商七");
        PurchaseSupplier s8 = supplier(8L, "SUP002", "供应商八");
        when(supplierMapper.selectBatchIds(List.of(7L, 8L))).thenReturn(List.of(s7, s8));

        SupplierPortalDtos.LoginResponse res = service.login(new SupplierPortalDtos.LoginRequest("supplier_a", "pwd"));

        assertThat(res.token()).isNull();
        assertThat(res.choices()).extracting(SupplierPortalDtos.SupplierChoice::supplierId).containsExactly(7L, 8L);
    }

    @Test
    @DisplayName("密码错误：抛 AuthException")
    void login_badPassword_rejected() {
        when(userMapper.selectByUsernameAndTenant(TENANT, "supplier_a")).thenReturn(user);
        when(passwordEncoder.matches("bad", "hash")).thenReturn(false);

        assertThatThrownBy(() -> service.login(new SupplierPortalDtos.LoginRequest("supplier_a", "bad")))
                .isInstanceOf(AuthException.class);
    }

    @Test
    @DisplayName("无供应商角色：抛 AuthException")
    void login_noSupplierRole_rejected() {
        when(userMapper.selectByUsernameAndTenant(TENANT, "supplier_a")).thenReturn(user);
        when(passwordEncoder.matches("pwd", "hash")).thenReturn(true);
        when(linkMapper.hasSupplierRole(42L)).thenReturn(false);

        assertThatThrownBy(() -> service.login(new SupplierPortalDtos.LoginRequest("supplier_a", "pwd")))
                .isInstanceOf(AuthException.class);
    }

    @Test
    @DisplayName("未绑定供应商：抛 AuthException")
    void login_noSupplierLink_rejected() {
        when(userMapper.selectByUsernameAndTenant(TENANT, "supplier_a")).thenReturn(user);
        when(passwordEncoder.matches("pwd", "hash")).thenReturn(true);
        when(linkMapper.hasSupplierRole(42L)).thenReturn(true);
        when(linkMapper.listSupplierIdsForUser(42L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.login(new SupplierPortalDtos.LoginRequest("supplier_a", "pwd")))
                .isInstanceOf(AuthException.class);
    }

    @Test
    @DisplayName("选择供应商：未绑定该供应商时拒绝")
    void selectSupplier_notLinked_rejected() {
        when(userMapper.selectById(42L)).thenReturn(user);
        when(linkMapper.userLinkedToSupplier(42L, 9L)).thenReturn(false);

        assertThatThrownBy(() -> service.selectSupplier(42L, 9L)).isInstanceOf(AuthException.class);
    }

    @Test
    @DisplayName("选择供应商：已绑定则签发 token")
    void selectSupplier_linked_issuesToken() {
        when(userMapper.selectById(42L)).thenReturn(user);
        when(linkMapper.userLinkedToSupplier(42L, 7L)).thenReturn(true);
        when(jwtUtil.issueToken(eq(42L), eq(TENANT), anyList(), anyList(), any(Map.class), eq("supplier")))
                .thenReturn("token-xyz");

        SupplierPortalDtos.LoginResponse res = service.selectSupplier(42L, 7L);
        assertThat(res.token()).isEqualTo("token-xyz");
        assertThat(res.activeSupplierId()).isEqualTo(7L);
    }

    private static PurchaseSupplier supplier(long id, String no, String name) {
        PurchaseSupplier s = new PurchaseSupplier();
        s.setId(id);
        s.setSupplierNo(no);
        s.setName(name);
        return s;
    }
}
