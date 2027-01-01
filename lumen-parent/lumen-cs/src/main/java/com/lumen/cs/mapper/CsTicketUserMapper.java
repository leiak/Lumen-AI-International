package com.lumen.cs.mapper;

import com.lumen.cs.entity.CsTicketUserRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 工单处理人 / 操作人只读查询（4.61）.
 *
 * <p>{@code sys_user} 不在 MyBatis-Plus 租户忽略名单里，{@code TenantLineInnerInterceptor}
 * 会再注入 {@code tenant_id} 条件，因此调用方必须保证 {@code TenantContext} 已是目标租户。
 */
@Mapper
public interface CsTicketUserMapper {

    @Select("""
            SELECT id AS id, username AS username, real_name AS realName
            FROM sys_user
            WHERE tenant_id = #{tenantId}
              AND deleted = 0
              AND status = 1
            ORDER BY id
            """)
    List<CsTicketUserRow> selectAssignableUsers(@Param("tenantId") Long tenantId);

    @Select("""
            SELECT id AS id, username AS username, real_name AS realName
            FROM sys_user
            WHERE tenant_id = #{tenantId}
              AND deleted = 0
              AND id = #{userId}
            """)
    CsTicketUserRow selectUser(@Param("tenantId") Long tenantId, @Param("userId") Long userId);
}
