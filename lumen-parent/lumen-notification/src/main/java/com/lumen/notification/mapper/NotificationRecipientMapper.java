package com.lumen.notification.mapper;

import com.lumen.notification.entity.RecipientUserRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 接收方只读查询（跨表 SQL 显式带 tenant_id，4.57）. */
@Mapper
public interface NotificationRecipientMapper {

    @Select("SELECT id AS user_id, email, phone, real_name FROM sys_user "
            + "WHERE tenant_id = #{tenantId} AND id = #{userId} AND deleted = 0")
    RecipientUserRow selectUser(@Param("tenantId") Long tenantId, @Param("userId") Long userId);

    @Select("SELECT u.id AS user_id, u.email, u.phone, u.real_name "
            + "FROM t_customer_user_link l JOIN sys_user u ON u.id = l.user_id "
            + "WHERE l.tenant_id = #{tenantId} AND l.customer_id = #{customerId} "
            + "AND l.deleted = 0 AND u.deleted = 0 AND u.status = 1 "
            + "ORDER BY l.is_primary DESC, l.id ASC")
    List<RecipientUserRow> selectCustomerUsers(@Param("tenantId") Long tenantId,
                                               @Param("customerId") Long customerId);

    @Select("SELECT customer_id FROM t_order WHERE tenant_id = #{tenantId} AND id = #{orderId} AND deleted = 0")
    Long selectOrderCustomerId(@Param("tenantId") Long tenantId, @Param("orderId") Long orderId);

    @Select("SELECT order_no FROM t_order WHERE tenant_id = #{tenantId} AND id = #{orderId} AND deleted = 0")
    String selectOrderNo(@Param("tenantId") Long tenantId, @Param("orderId") Long orderId);

    /** 工单归属客户（4.65）：crm.ticket.* 事件未携带 customerId，订阅器回查。 */
    @Select("SELECT customer_id FROM t_crm_ticket WHERE tenant_id = #{tenantId} AND id = #{ticketId} AND deleted = 0")
    Long selectTicketCustomerId(@Param("tenantId") Long tenantId, @Param("ticketId") Long ticketId);

    /** 工单标题（4.65）：TICKET_CREATED 模板 vars 用。 */
    @Select("SELECT title FROM t_crm_ticket WHERE tenant_id = #{tenantId} AND id = #{ticketId} AND deleted = 0")
    String selectTicketTitle(@Param("tenantId") Long tenantId, @Param("ticketId") Long ticketId);
}
