package com.lumen.customer.security;

import com.lumen.common.exception.AuthException;
import com.lumen.common.security.JwtUtil;
import com.lumen.customer.dto.*;
import com.lumen.rbac.entity.SysUser;
import com.lumen.rbac.mapper.SysUserMapper;
import com.lumen.rbac.mapper.SysUserRoleMapper;
import com.lumen.wms.entity.WmsCustomer;
import com.lumen.wms.mapper.WmsCustomerMapper;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortalAuthServiceTest {

    @Mock SysUserMapper userMapper;
    @Mock SysUserRoleMapper userRoleMapper;
    @Mock WmsCustomerMapper customerMapper;
    @InjectMocks PortalAuthService service;

    // Use real JwtUtil + real PasswordEncoder so we can verify token audience / password match
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final JwtUtil jwtUtil = new JwtUtil(
        "0123456789abcdef0123456789abcdef",  // match fixture used in JwtUtilTest
        7200L,                                 // 2h access
        604800L,                               // 7d refresh
        "lumen"
    );
    private final String RAW_PASSWORD = "password123";
    private final String HASH = passwordEncoder.encode(RAW_PASSWORD);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        // Manually wire real collaborators (since @InjectMocks won't pick up these final fields)
        service.passwordEncoder = passwordEncoder;
        service.jwtUtil = jwtUtil;
    }

    private SysUser userWithHash() {
        SysUser u = new SysUser();
        u.setId(2L);
        u.setUsername("alice");
        u.setPasswordHash(HASH);
        return u;
    }

    @Test
    void login_singleCustomer_returnsTokenWithAudPortal() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        when(userRoleMapper.hasCustomerRole(2L)).thenReturn(true);
        when(userRoleMapper.listCustomerIdsForUser(2L)).thenReturn(List.of(42L));
        WmsCustomer c = new WmsCustomer(); c.setId(42L); c.setCode("C001"); c.setName("Acme");
        when(customerMapper.selectById(42L)).thenReturn(c);

        PortalLoginResponse resp = service.login(new PortalLoginRequest("alice", RAW_PASSWORD));
        assertNotNull(resp.token());
        assertEquals(42L, resp.activeCustomerId());
        assertNull(resp.choices());
        assertEquals("portal", jwtUtil.getAudience(resp.token()));
    }

    /**
     * 4.5C-2 — 商家门户对账/付款/调账单三个新端点需要三个新 authority,
     * 它们必须出现在登录所发 token 的 perms claim 里。
     *
     * <p>4.6 追加 4 个 {@code customer:freight_order:view / create / confirm / cancel},
     * 4.7 再追加 1 个 {@code customer:freight_order:update} —— 共 5 个 freight_order
     * 权限码 (门户货运委托单 6 个端点的 authority)。断言是<b>精确匹配</b>
     * ({@code containsExactlyInAnyOrder}) —— 多一个少一个都红, 这正是我们要的漏斗。
     */
    @Test
    void login_issuedTokenCarriesMerchantBillingAuthorities() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        when(userRoleMapper.hasCustomerRole(2L)).thenReturn(true);
        when(userRoleMapper.listCustomerIdsForUser(2L)).thenReturn(List.of(42L));
        WmsCustomer c = new WmsCustomer(); c.setId(42L); c.setCode("C001"); c.setName("Acme");
        when(customerMapper.selectById(42L)).thenReturn(c);

        PortalLoginResponse resp = service.login(new PortalLoginRequest("alice", RAW_PASSWORD));

        // 用真实 JwtUtil 解回 perms claim。CUSTOMER_PERMS 是硬编码常量, 不查
        // sys_role_permission —— 只做 V42 / V43 的 seed (4.6 的 4 个门户权限种在
        // V42 的 sys_permission id 182..185, 4.7 的自助编辑权限种在 V43 的 id 186)
        // 而漏改这个常量, 新端点会全 403 且日志看不出原因。这条测试是那道漏斗的唯一防线。
        Claims claims = jwtUtil.parse(resp.token());
        List<String> perms = claims.get("perms", List.class);
        assertThat(perms).containsExactlyInAnyOrder(
            "customer:track:view",
            "customer:order:create",
            "customer:order:view",
            "customer:order:cancel",
            "customer:invoice:view",
            "customer:recon:view",
            "customer:payment:view",
            "customer:adjustment:view",
            "customer:adjustment:create",
            "customer:profile:view",
            "customer:profile:edit",
            // 4.6 / 4.7 — 货运委托单 (门户端 5 个)
            "customer:freight_order:view",
            "customer:freight_order:create",
            "customer:freight_order:confirm",
            "customer:freight_order:cancel",
            "customer:freight_order:update",
            // 4.13 — 询价与报价门户端 (V46 的 6 个权限)
            "customer:inquiry:create",
            "customer:inquiry:view",
            "customer:quotation:view",
            "customer:quotation:accept",
            "customer:quotation:reject",
            "customer:quotation:mark-view",
            // 4.14 — 订舱提单门户端 (V48 的 3 个权限)
            "customer:bl:view",
            "customer:bl:confirm",
            "customer:bl:return", "customer:customs:view", "customer:segment:view", "customer:handling:view",
            // 4.19 — 逆向物流门户端 (V53 seed 到 sys_permission id 282, 并绑 role 14)
            "customer:reverse:view",
            // 4.60 — 门户订舱/补料/集装箱只读 (V68 seed 到 sys_permission id 341..343, 并绑 role 14)
            "customer:booking:view",
            "customer:si:view",
            "customer:container:view",
            // 4.64 — 门户工单自助 (V71 seed 到 sys_permission id 358..361, 并绑 role 14)
            "customer:ticket:create",
            "customer:ticket:view",
            "customer:ticket:rate",
            "customer:ticket:comment");
    }

    @Test
    void login_multiCustomer_returnsMfaChoiceRequiredNoToken() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        when(userRoleMapper.hasCustomerRole(2L)).thenReturn(true);
        when(userRoleMapper.listCustomerIdsForUser(2L)).thenReturn(List.of(42L, 43L));
        WmsCustomer c1 = new WmsCustomer(); c1.setId(42L); c1.setCode("C001"); c1.setName("Acme");
        WmsCustomer c2 = new WmsCustomer(); c2.setId(43L); c2.setCode("C002"); c2.setName("Beta");
        when(customerMapper.selectBatchIds(List.of(42L, 43L))).thenReturn(List.of(c1, c2));

        PortalLoginResponse resp = service.login(new PortalLoginRequest("alice", RAW_PASSWORD));
        assertNull(resp.token());
        assertNull(resp.activeCustomerId());
        assertEquals(2, resp.choices().size());
        assertEquals(42L, resp.choices().get(0).id());
    }

    @Test
    void login_userWithoutCustomerRole_throwsAuthException() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        when(userRoleMapper.hasCustomerRole(2L)).thenReturn(false);

        assertThrows(AuthException.class, () -> service.login(new PortalLoginRequest("alice", RAW_PASSWORD)));
    }

    @Test
    void selectCustomer_validPair_returnsToken() {
        SysUser u = userWithHash();
        when(userMapper.selectById(2L)).thenReturn(u);
        when(userRoleMapper.userLinkedToCustomer(2L, 42L)).thenReturn(true);

        PortalLoginResponse resp = service.selectCustomer(2L, 42L);
        assertNotNull(resp.token());
        assertEquals(42L, resp.activeCustomerId());
    }

    @Test
    void login_wrongPassword_throwsAuthException() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        // hasCustomerRole and listCustomerIdsForUser are never called because password fails first

        assertThrows(AuthException.class,
            () -> service.login(new PortalLoginRequest("alice", "wrong-password")));
    }

    @Test
    void login_userNotFound_throwsAuthException() {
        when(userMapper.selectByUsernameAndTenant(1L, "ghost")).thenReturn(null);

        assertThrows(AuthException.class,
            () -> service.login(new PortalLoginRequest("ghost", RAW_PASSWORD)));
    }

    @Test
    void login_noCustomerLinks_throwsAuthException() {
        SysUser u = userWithHash();
        when(userMapper.selectByUsernameAndTenant(1L, "alice")).thenReturn(u);
        when(userRoleMapper.hasCustomerRole(2L)).thenReturn(true);
        when(userRoleMapper.listCustomerIdsForUser(2L)).thenReturn(List.of());  // empty

        assertThrows(AuthException.class,
            () -> service.login(new PortalLoginRequest("alice", RAW_PASSWORD)));
    }

    @Test
    void selectCustomer_userNotFound_throwsAuthException() {
        when(userMapper.selectById(99L)).thenReturn(null);

        assertThrows(AuthException.class,
            () -> service.selectCustomer(99L, 42L));
    }

    @Test
    void selectCustomer_userNotLinked_throwsAuthException() {
        when(userMapper.selectById(2L)).thenReturn(userWithHash());
        when(userRoleMapper.userLinkedToCustomer(2L, 99L)).thenReturn(false);

        assertThrows(AuthException.class,
            () -> service.selectCustomer(2L, 99L));
    }

    @Test
    void me_returnsChoicesWithCorrectIsPrimary() {
        SysUser u = userWithHash();
        when(userMapper.selectById(2L)).thenReturn(u);
        when(userRoleMapper.userLinkedToCustomer(2L, 42L)).thenReturn(true);
        when(userRoleMapper.listCustomerIdsForUser(2L)).thenReturn(List.of(42L, 43L));
        WmsCustomer c1 = new WmsCustomer(); c1.setId(42L); c1.setCode("C001"); c1.setName("Acme");
        WmsCustomer c2 = new WmsCustomer(); c2.setId(43L); c2.setCode("C002"); c2.setName("Beta");
        when(customerMapper.selectBatchIds(List.of(42L, 43L))).thenReturn(List.of(c1, c2));
        when(customerMapper.selectById(42L)).thenReturn(c1);

        PortalMeResponse resp = service.me(2L, 42L);
        assertEquals(2, resp.allChoices().size());
        assertTrue(resp.allChoices().stream().anyMatch(x -> x.id() == 42L && x.isPrimary()));
        assertTrue(resp.allChoices().stream().anyMatch(x -> x.id() == 43L && !x.isPrimary()));
        assertEquals("Acme", resp.activeCustomerName());
    }
}
