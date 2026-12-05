package com.lumen.booking.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.booking.entity.Booking;
import org.apache.ibatis.annotations.Mapper;

/** Booking mapper. */
@Mapper
public interface BookingMapper extends BaseMapper<Booking> {
}
