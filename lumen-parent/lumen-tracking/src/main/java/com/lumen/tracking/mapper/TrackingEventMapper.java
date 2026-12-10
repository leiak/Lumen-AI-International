package com.lumen.tracking.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.tracking.entity.TrackingEvent;
import org.apache.ibatis.annotations.Mapper;

/** TrackingEvent mapper. */
@Mapper
public interface TrackingEventMapper extends BaseMapper<TrackingEvent> {
}
