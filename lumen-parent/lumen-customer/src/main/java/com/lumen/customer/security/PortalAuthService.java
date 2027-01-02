package com.lumen.customer.security;

import com.lumen.common.exception.AuthException;
import com.lumen.common.security.JwtUtil;
import com.lumen.customer.dto.PortalCustomerChoice;
import com.lumen.customer.dto.PortalLoginRequest;
import com.lumen.customer.dto.PortalLoginResponse;
import com.lumen.customer.dto.PortalMeResponse;
import com.lumen.customer.error.PortalErrorCode;
import com.lumen.rbac.entity.SysUser;
import com.lumen.rbac.mapper.SysUserMapper;
import com.lumen.rbac.mapper.SysUserRoleMapper;
import com.lumen.wms.entity.WmsCustomer;
import com.lumen.wms.mapper.WmsCustomerMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 4.5A.2-T2.4 — 客户门户 (B2B) 登录 / 客户选择 / me 三入口核心服务.
 *
 * <p>三个对外方法:
 * <ul>
 *   <li>{@link #login(PortalLoginRequest)} — 用户名密码登录; 单客户直接发 portal token,
 *       多客户返 choices (不带 token) 让前端走 MFA-like "选客户" 步.</li>
 *   <li>{@link #selectCustomer(Long, Long)} — 多客户登录流的第二步: 校验 user↔customer
 *       关联后发 token.</li>
 *   <li>{@link #me(Long, Long)} — 给前端一份"我是谁 / 当前激活哪个客户 / 我还能切哪几个".</li>
 * </ul>
 *
 * <p>field visibility note: {@code passwordEncoder} 和 {@code jwtUtil}
 * 是 package-private + {@code @Autowired}, 不是 {@code private final},
 * 因为 {@code PortalAuthServiceTest} 走纯 Mockito 单测 (无 Spring context),
 * 必须在 {@code @BeforeEach} 里手动塞真实编码器/JWT. mapper 是 {@code @Mock} 注入,
 * 保持 package-private 让 mock setter 也能直接访问.
 */
@Service
public class PortalAuthService {

    /** tenant_id 硬编码 = 1 (MVP 单租户). 后续 4.5B 接 SAML/IdP 时换成 tenant 解析. */
    private static final long DEFAULT_TENANT_ID = 1L;

    /**
     * 客户门户 (B2B) 用户登录后统一拥有的 customer:* 权限.
     * 在 {@link #issueToken} 中塞进 JWT perms claim, 避免 controller 还要解 JWT 才能鉴权.
     *
     * <p>4.5B.2 增补 {@code customer:order:cancel} — {@code PortalOrderController.cancel}
     * 的 {@code @PreAuthorize} 依赖它; 漏了会让所有客户下单门户的取消端点返回 403.
     * (该 code 由 V36 seed 到 {@code sys_permission} + 绑 role 14, 与 4.5A.1 的
     * {@code customer:track:view} (V33 id 159) 同款.)
     *
     * <p><b>4.5C-2 增补 {@code customer:payment:view / adjustment:view / adjustment:create}</b> ——
     * 对应 V40 seed 的 3 个新权限码。<b>这个常量与 {@code sys_role_permission} 是两条独立通路</b>:
     * 它在登录时原样写进 JWT perms claim, 不查库。所以 V40 的 seed 改了还不够,
     * 这里也必须同步 —— {@code PortalAuthServiceTest#login_issuedTokenCarriesMerchantBillingAuthorities}
     * 锁的就是这一环。
     *
     * <p><b>4.6 增补 {@code customer:freight_order:view / create / confirm / cancel}</b> ——
     * 对应 V42 seed 的 4 个新权限码 (id 182..185, 绑 role 14 customer)。这 4 个 code
     * 与 {@code sys_role_permission} <b>仍是两条独立通路</b>: 门户 token 的 perms claim
     * 直接来自本常量, 不查库 —— V42 的 seed 改了还不够, 这里也必须同步。
     * 漏了任何一个, 对应的门户货运委托单端点就永远 403, 而且日志看不出原因。
     *
     * <p><b>4.7 增补 {@code customer:freight_order:update}</b> —— 对应 V43 seed 的
     * 新权限码 (id 186, 绑 role 14 customer)。与 {@code sys_role_permission} 仍是
     * <b>两条独立通路</b> —— 本常量原样写进 JWT perms claim, 不查库, 两边都要改。
     *
     * <p>注意 {@code customer:invoice:view} 与 {@code customer:recon:view} <b>不在</b>本次增量里
     * —— 它们 V33 就已 seed (id 162 / 163), 再种会撞 {@code sys_permission} 的
     * {@code uk_perm_tenant_code (tenant_id, code)} 唯一键 (V37 踩过这个坑)。
     */
    private static final List<String> CUSTOMER_PERMS = List.of(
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
        // 4.6 — 货运委托单 (V42 seed 到 sys_permission id 182..185, 并绑 role 14)
        "customer:freight_order:view",
        "customer:freight_order:create",
        "customer:freight_order:confirm",
        "customer:freight_order:cancel",
        // 4.7 — 客户自助编辑 (V43 seed 到 sys_permission id 186, 并绑 role 14)
        "customer:freight_order:update",
        // 4.13 — 询价与报价门户端 (V46 seed 到 sys_permission id 201..206, 并绑 role 14)
        "customer:inquiry:create",
        "customer:inquiry:view",
        "customer:quotation:view",
        "customer:quotation:accept",
        "customer:quotation:reject",
        "customer:quotation:mark-view",
        // 4.14 — 订舱提单门户端 (V48 seed 到 sys_permission id 236..238, 并绑 role 14)
        "customer:bl:view",
        "customer:bl:confirm",
        "customer:bl:return",
        // 4.16 — 报关关务门户端 (V50 seed 到 sys_permission id 264, 并绑 role 14)
        "customer:customs:view",
        // 4.17 — 多式联运段门户端 (V51 seed 到 sys_permission id 270, 并绑 role 14)
        "customer:segment:view",
        // 4.18 — 装卸换装转运门户端 (V52 seed 到 sys_permission id 276, 并绑 role 14)
        "customer:handling:view",
        // 4.19 — 逆向物流门户端 (V53 seed 到 sys_permission id 282, 并绑 role 14)
        "customer:reverse:view",
        // 4.60 — 门户订舱/补料/集装箱只读 (V68 seed 到 sys_permission id 341..343, 并绑 role 14)
        "customer:booking:view",
        "customer:si:view",
        "customer:container:view",
        // 4.64 — 门户工单自助 (V71 seed 到 sys_permission id 358..361, 并绑 role 14)。
        //   与 sys_role_permission 仍是两条独立通路 —— 本常量原样写进 JWT perms claim,
        //   不查库; 漏了任何一个, 对应门户工单端点就永远 403。
        "customer:ticket:create",
        "customer:ticket:view",
        "customer:ticket:rate",
        "customer:ticket:comment"
    );

    @Autowired SysUserMapper userMapper;
    @Autowired SysUserRoleMapper userRoleMapper;
    @Autowired WmsCustomerMapper customerMapper;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwtUtil;

    public PortalLoginResponse login(PortalLoginRequest req) {
        SysUser user = userMapper.selectByUsernameAndTenant(DEFAULT_TENANT_ID, req.username());
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new AuthException(PortalErrorCode.PORTAL_AUTH_INVALID.getCode(),
                                    PortalErrorCode.PORTAL_AUTH_INVALID.getMessage());
        }
        if (!userRoleMapper.hasCustomerRole(user.getId())) {
            throw new AuthException(PortalErrorCode.PORTAL_NO_CUSTOMER_ROLE.getCode(),
                                    PortalErrorCode.PORTAL_NO_CUSTOMER_ROLE.getMessage());
        }
        List<Long> customerIds = userRoleMapper.listCustomerIdsForUser(user.getId());
        if (customerIds.isEmpty()) {
            throw new AuthException(PortalErrorCode.PORTAL_NO_CUSTOMER_LINK.getCode(),
                                    PortalErrorCode.PORTAL_NO_CUSTOMER_LINK.getMessage());
        }
        if (customerIds.size() == 1) {
            return issueToken(user, customerIds.get(0));
        }
        // 多客户: 返 choices 不返 token
        List<WmsCustomer> customers = customerMapper.selectBatchIds(customerIds);
        List<PortalCustomerChoice> choices = customers.stream()
            .map(c -> new PortalCustomerChoice(c.getId(), c.getCode(), c.getName(), false))
            .toList();
        return new PortalLoginResponse(null, null, choices, user.getId(), user.getUsername(), user.getRealName());
    }

    public PortalLoginResponse selectCustomer(Long userId, Long customerId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new AuthException(PortalErrorCode.PORTAL_USER_NOT_FOUND.getCode(),
                                    PortalErrorCode.PORTAL_USER_NOT_FOUND.getMessage());
        }
        if (!userRoleMapper.userLinkedToCustomer(userId, customerId)) {
            throw new AuthException(PortalErrorCode.PORTAL_USER_NOT_LINKED.getCode(),
                                    PortalErrorCode.PORTAL_USER_NOT_LINKED.getMessage());
        }
        return issueToken(user, customerId);
    }

    public PortalMeResponse me(Long userId, Long activeCustomerId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new AuthException(PortalErrorCode.PORTAL_USER_NOT_FOUND.getCode(),
                                    PortalErrorCode.PORTAL_USER_NOT_FOUND.getMessage());
        }
        if (!userRoleMapper.userLinkedToCustomer(userId, activeCustomerId)) {
            throw new AuthException(PortalErrorCode.PORTAL_USER_NOT_LINKED.getCode(),
                                    PortalErrorCode.PORTAL_USER_NOT_LINKED.getMessage());
        }
        WmsCustomer c = customerMapper.selectById(activeCustomerId);
        List<Long> ids = userRoleMapper.listCustomerIdsForUser(userId);
        List<WmsCustomer> all = customerMapper.selectBatchIds(ids);
        List<PortalCustomerChoice> choices = all.stream()
            .map(x -> new PortalCustomerChoice(x.getId(), x.getCode(), x.getName(), x.getId().equals(activeCustomerId)))
            .toList();
        return new PortalMeResponse(user.getId(), user.getUsername(), user.getRealName(),
            activeCustomerId, c == null ? null : c.getName(), choices);
    }

    /**
     * issue 一个 aud=portal / 含 active_customer_id claim 的 JWT, 把 {@link #CUSTOMER_PERMS}
     * 里全部 customer:* 权限统一塞 perms (避免 controller 还要解 JWT 才能鉴权).
     */
    private PortalLoginResponse issueToken(SysUser user, Long customerId) {
        Map<String, Object> extra = Map.of("active_customer_id", customerId);
        String token = jwtUtil.issueToken(user.getId(), DEFAULT_TENANT_ID,
            List.of("customer"),
            CUSTOMER_PERMS,
            extra, "portal");
        return new PortalLoginResponse(token, customerId, null, user.getId(), user.getUsername(), user.getRealName());
    }
}
