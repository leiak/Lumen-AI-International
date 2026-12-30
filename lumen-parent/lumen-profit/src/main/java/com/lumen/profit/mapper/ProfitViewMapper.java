package com.lumen.profit.mapper;

import com.lumen.profit.entity.ProfitOrderRow;
import com.lumen.profit.entity.ProfitSegmentRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/**
 * 分润域只读视图 Mapper（4.56）.
 *
 * <p>只读 {@code t_order} / {@code t_order_segment} / {@code t_billing_accrual}：
 * 收入口径 = ORDER 业务方向 RECEIVABLE 且未 RELEASED/OPEN_FAILED 的暂估净额合计.
 */
@Mapper
public interface ProfitViewMapper {

    @Select("""
            SELECT id, sales_id, settlement_currency, locked_exchange_rate
            FROM t_order
            WHERE id = #{orderId} AND tenant_id = #{tenantId} AND deleted = 0
            """)
    ProfitOrderRow selectOrder(@Param("tenantId") Long tenantId, @Param("orderId") Long orderId);

    @Select("""
            SELECT id, segment_no, segment_no_label, segment_mode, carrier_id, segment_status
            FROM t_order_segment
            WHERE tenant_id = #{tenantId} AND order_id = #{orderId}
              AND deleted = 0 AND segment_status <> 'CANCELLED'
            ORDER BY segment_no, id
            """)
    List<ProfitSegmentRow> selectSegments(@Param("tenantId") Long tenantId,
                                          @Param("orderId") Long orderId);

    @Select("""
            SELECT COALESCE(SUM(net_amount), 0)
            FROM t_billing_accrual
            WHERE tenant_id = #{tenantId} AND business_type = 'ORDER' AND business_id = #{orderId}
              AND direction = 'RECEIVABLE' AND deleted = 0
              AND status NOT IN ('RELEASED','OPEN_FAILED')
            """)
    BigDecimal sumReceivable(@Param("tenantId") Long tenantId, @Param("orderId") Long orderId);
}
