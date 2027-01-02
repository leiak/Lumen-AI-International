package com.lumen.cs.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * t_order 只读视图 Mapper（4.66）：联动建单解析 customerId。
 * 先例：{@code WmsDeliveryExceptionViewMapper}（cs 只读 dispatch 拥有的表）。
 */
@Mapper
public interface OrderViewMapper {

    @Select("SELECT customer_id FROM t_order WHERE tenant_id = #{tenantId} "
            + "AND id = #{orderId} AND deleted = 0")
    Long selectCustomerId(@Param("tenantId") Long tenantId, @Param("orderId") Long orderId);
}
