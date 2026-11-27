package com.lumen.cs.mapper;

import com.lumen.cs.entity.CsHandlerUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * cs 处理人（cs_supervisor / cs_manager）只读查询 Mapper（Iteration 4.11）.
 *
 * <p><b>不新增模块依赖</b>：{@code lumen-cs} 不依赖 {@code lumen-rbac}（虽然传递依赖已经在了，
 * 但传递依赖不该被当契约用）⇒ 沿用仓里既有的跨模块只读 mapper 做法
 * （先例：{@code WmsDeliveryExceptionViewMapper} 读 dispatch 拥有的 {@code wms_delivery_exception}）。
 *
 * <p><b>租户口径（承重）:</b> {@code sys_user} / {@code sys_role} / {@code sys_user_role}
 * 都<b>不在</b> {@code MybatisPlusConfig} 的租户忽略名单里 ⇒ MP 的
 * {@code TenantLineInnerInterceptor} 会给这条 SQL 注入 {@code tenant_id = <TenantContext.get() 或 0>}。
 * ⇒ <b>调用方必须先把 TenantContext 设成目标租户</b>，否则注入的条件（0）与这里的显式条件
 * （目标租户）冲突 ⇒ 永远零行。
 * 两条调用链都满足这个前提：扫描器在 {@code scanTenant} 里显式 set；
 * CS 工作台跑在请求线程里由过滤器 set。
 *
 * <p><b>ORDER BY u.id</b> ⇒ 「该租户内第一个承担该角色的用户」是确定的（4.2 spec §4.2 第 2 步的语义）。
 */
@Mapper
public interface CsUserRoleViewMapper {

    @Select("""
            SELECT u.id AS userId, u.username AS username, r.code AS roleCode
            FROM sys_user u
            JOIN sys_user_role ur ON ur.user_id = u.id AND ur.tenant_id = u.tenant_id
            JOIN sys_role r ON r.id = ur.role_id AND r.tenant_id = ur.tenant_id
            WHERE u.tenant_id = #{tenantId}
              AND u.deleted = 0
              AND u.status = 1
              AND r.deleted = 0
              AND r.code IN ('cs_supervisor', 'cs_manager')
            ORDER BY u.id, r.code
            """)
    List<CsHandlerUser> selectCsHandlers(@Param("tenantId") Long tenantId);
}
