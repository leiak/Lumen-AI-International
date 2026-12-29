package com.lumen.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.wms.entity.WmsPickTask;
import com.lumen.wms.entity.WmsPickWave;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 拣货波次 / 任务 Mapper（4.54）. */
@Mapper
public interface WmsPickWaveMapper extends BaseMapper<WmsPickWave> {

    @Select("SELECT id, tenant_id, wave_id, outbound_note_id, outbound_line_id, warehouse_id, location_id, "
            + "item_id, qty, picked_qty, status, picked_at, seq_no, created_at, updated_at, deleted, version "
            + "FROM wms_pick_task WHERE wave_id = #{waveId} AND deleted = 0 ORDER BY seq_no ASC")
    List<WmsPickTask> selectTasksByWaveId(@Param("waveId") Long waveId);

    @Insert("INSERT INTO wms_pick_task "
            + "(tenant_id, wave_id, outbound_note_id, outbound_line_id, warehouse_id, location_id, item_id, "
            + " qty, picked_qty, status, picked_at, seq_no, created_at, updated_at, deleted, version) "
            + "VALUES (#{tenantId}, #{waveId}, #{outboundNoteId}, #{outboundLineId}, #{warehouseId}, "
            + " #{locationId}, #{itemId}, #{qty}, #{pickedQty}, #{status}, #{pickedAt}, #{seqNo}, "
            + " NOW(), NOW(), 0, 1)")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertTask(WmsPickTask task);

    @Update("UPDATE wms_pick_task "
            + "SET picked_qty = #{pickedQty}, status = #{status}, picked_at = #{pickedAt}, "
            + "    updated_at = NOW(), version = version + 1 "
            + "WHERE id = #{id} AND deleted = 0")
    int updateTaskById(WmsPickTask task);

    @Select("SELECT id, tenant_id, wave_id, outbound_note_id, outbound_line_id, warehouse_id, location_id, "
            + "item_id, qty, picked_qty, status, picked_at, seq_no, created_at, updated_at, deleted, version "
            + "FROM wms_pick_task WHERE id = #{id} AND deleted = 0")
    WmsPickTask selectTaskById(@Param("id") Long id);

    /** 出库单是否仍被活动波次（PENDING/PICKING）中的任务引用. */
    @Select("SELECT COUNT(*) FROM wms_pick_task t "
            + "JOIN wms_pick_wave w ON w.id = t.wave_id "
            + "WHERE t.outbound_note_id = #{outboundNoteId} "
            + "  AND t.deleted = 0 AND w.deleted = 0 "
            + "  AND w.status IN ('PENDING','PICKING')")
    int countActiveWaveTaskByNote(@Param("outboundNoteId") Long outboundNoteId);

    @Update("UPDATE wms_pick_task SET status = #{status}, updated_at = NOW(), version = version + 1 "
            + "WHERE wave_id = #{waveId} AND deleted = 0")
    int updateTasksStatusByWaveId(@Param("waveId") Long waveId, @Param("status") String status);
}
