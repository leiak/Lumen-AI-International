package com.lumen.cs.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.cs.entity.TicketSlaConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/** CRM 工单 SLA 配置 Mapper（4.66）。 */
@Mapper
public interface TicketSlaConfigMapper extends BaseMapper<TicketSlaConfig> {

    /**
     * DB 会话时钟（4.66）：SLA deadline 计算/超时判定统一用 DB 时钟，
     * 避免 JVM 与 DB 时区错位（测试环境 JVM=UTC、DB=+8）。
     */
    @Select("SELECT NOW(3)")
    LocalDateTime selectDbNow();
}
