package com.lumen.forecast.mapper;

import com.lumen.forecast.entity.ForecastOrderRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单只读视图 Mapper（4.55）.
 *
 * <p>只读 lumen-order 的 {@code t_order}：按租户 + {@code created_at} 窗取未取消订单，
 * 由服务层按维度过滤并在 Java 侧归期（避免动态 SQL）.
 */
@Mapper
public interface ForecastOrderViewMapper {

    @Select("""
            SELECT customer_id, origin_port_id, dest_port_id, total_weight_kg, created_at
            FROM t_order
            WHERE tenant_id = #{tenantId}
              AND deleted = 0
              AND order_status NOT IN ('CANCELLED','VOID')
              AND created_at >= #{from}
              AND created_at < #{to}
            """)
    List<ForecastOrderRow> selectOrders(@Param("tenantId") Long tenantId,
                                        @Param("from") LocalDateTime from,
                                        @Param("to") LocalDateTime to);
}
