package com.lumen.notification.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.notification.entity.NotificationMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface NotificationMessageMapper extends BaseMapper<NotificationMessage> {

    /** 跨租户扫描到期重试行（调度线程无 TenantContext；逐行由调用方 set/restore）. */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM t_notification_message WHERE deleted = 0 AND status = 'RETRYING' "
            + "AND next_retry_at IS NOT NULL AND next_retry_at <= #{now} ORDER BY id ASC LIMIT #{limit}")
    List<NotificationMessage> selectDueRetrying(@Param("now") LocalDateTime now, @Param("limit") int limit);
}
