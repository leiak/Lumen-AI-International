package com.lumen.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.wms.entity.WmsMoveLine;
import com.lumen.wms.entity.WmsMoveOrder;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 移库单主表 / 行表 Mapper（4.54）. */
@Mapper
public interface WmsMoveOrderMapper extends BaseMapper<WmsMoveOrder> {

    @Select("SELECT id, tenant_id, move_id, line_no, item_id, from_location_id, to_location_id, qty, "
            + "created_at, updated_at, deleted, version "
            + "FROM wms_move_line WHERE move_id = #{moveId} AND deleted = 0 ORDER BY line_no ASC")
    List<WmsMoveLine> selectLinesByMoveId(@Param("moveId") Long moveId);

    @Insert("INSERT INTO wms_move_line "
            + "(tenant_id, move_id, line_no, item_id, from_location_id, to_location_id, qty, "
            + " created_at, updated_at, deleted, version) "
            + "VALUES (#{tenantId}, #{moveId}, #{lineNo}, #{itemId}, #{fromLocationId}, #{toLocationId}, "
            + " #{qty}, NOW(), NOW(), 0, 1)")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertLine(WmsMoveLine line);

    /** 物理删除整单行（整量替换 / 删除单据前清理）. */
    @Delete("DELETE FROM wms_move_line WHERE move_id = #{moveId}")
    int deleteLinesByMoveId(@Param("moveId") Long moveId);

    @Select("SELECT id, tenant_id, move_id, line_no, item_id, from_location_id, to_location_id, qty, "
            + "created_at, updated_at, deleted, version "
            + "FROM wms_move_line WHERE id = #{id} AND deleted = 0")
    WmsMoveLine selectLineById(@Param("id") Long id);

    @Delete("DELETE FROM wms_move_line WHERE id = #{id}")
    int deleteLineById(@Param("id") Long id);
}
