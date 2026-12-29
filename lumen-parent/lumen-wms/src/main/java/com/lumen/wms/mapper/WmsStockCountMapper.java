package com.lumen.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.wms.entity.WmsStockCount;
import com.lumen.wms.entity.WmsStockCountLine;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 盘点单主表 / 行表 Mapper（4.54）. 快照查询直接走 {@code WmsInventoryMapper}. */
@Mapper
public interface WmsStockCountMapper extends BaseMapper<WmsStockCount> {

    @Select("SELECT id, tenant_id, count_id, line_no, location_id, item_id, book_qty, actual_qty, "
            + "diff_qty, remark, created_at, updated_at, deleted, version "
            + "FROM wms_stock_count_line WHERE count_id = #{countId} AND deleted = 0 ORDER BY line_no ASC")
    List<WmsStockCountLine> selectLinesByCountId(@Param("countId") Long countId);

    @Insert("INSERT INTO wms_stock_count_line "
            + "(tenant_id, count_id, line_no, location_id, item_id, book_qty, actual_qty, diff_qty, "
            + " remark, created_at, updated_at, deleted, version) "
            + "VALUES (#{tenantId}, #{countId}, #{lineNo}, #{locationId}, #{itemId}, #{bookQty}, "
            + " #{actualQty}, #{diffQty}, #{remark}, NOW(), NOW(), 0, 1)")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertLine(WmsStockCountLine line);

    @Update("UPDATE wms_stock_count_line "
            + "SET actual_qty = #{actualQty}, diff_qty = #{diffQty}, remark = #{remark}, "
            + "    updated_at = NOW(), version = version + 1 "
            + "WHERE id = #{id} AND deleted = 0")
    int updateLineById(WmsStockCountLine line);

    @Select("SELECT id, tenant_id, count_id, line_no, location_id, item_id, book_qty, actual_qty, "
            + "diff_qty, remark, created_at, updated_at, deleted, version "
            + "FROM wms_stock_count_line WHERE id = #{id} AND deleted = 0")
    WmsStockCountLine selectLineById(@Param("id") Long id);

    @Select("SELECT COALESCE(MAX(line_no), 0) FROM wms_stock_count_line WHERE count_id = #{countId}")
    Integer nextMaxLineNo(@Param("countId") Long countId);
}
