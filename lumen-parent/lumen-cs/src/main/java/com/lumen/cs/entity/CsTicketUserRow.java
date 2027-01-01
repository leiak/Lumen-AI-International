package com.lumen.cs.entity;

import lombok.Data;

/**
 * 工单处理人候选 / 操作人只读投影（4.61）.
 *
 * <p>由 {@code CsTicketUserMapper} 查询 {@code sys_user} 得到，刻意不引入 lumen-rbac 依赖
 * （沿用 {@link CsHandlerUser} 的只读投影做法）。
 */
@Data
public class CsTicketUserRow {
    private Long id;
    private String username;
    private String realName;

    /** 展示名：真实姓名优先，空白回落用户名。 */
    public String displayName() {
        return realName != null && !realName.isBlank() ? realName : username;
    }
}
