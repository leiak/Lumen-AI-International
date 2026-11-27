package com.lumen.cs.entity;

import lombok.Data;

/**
 * 承担 cs_supervisor / cs_manager 角色的用户（只读投影，Iteration 4.11）.
 *
 * <p>对应 {@code CsUserRoleViewMapper.selectCsHandlers} 的一行。
 * 刻意<b>不</b>用 record：MyBatis 的结果映射对 record 的构造器参数名有额外要求，
 * 本仓的实体一律是 Lombok {@code @Data} 的 POJO ⇒ 跟随既有风格。
 */
@Data
public class CsHandlerUser {
    /** {@code sys_user.id}。 */
    private Long userId;
    /** {@code sys_user.username}（<b>纯用户名</b>，不是 {@code alice@cs_supervisor} 复合串）。 */
    private String username;
    /** {@code sys_role.code}（{@code cs_supervisor} / {@code cs_manager}）。 */
    private String roleCode;
}
