package com.lumen.segment.entity;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 段域两个实体的字段→列名推导结果必须与 V51 列清单一致. */
class SegmentEntityColumnMappingTest {

    @Test
    @DisplayName("t_order_segment")
    void segmentColumns() {
        assertThat(columnsOf(OrderSegment.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "order_id", "segment_no", "segment_no_label", "segment_mode",
                "origin_id", "dest_id", "carrier_id", "etd", "eta",
                "segment_status", "handover_event_id", "request_id", "remark");
    }

    @Test
    @DisplayName("t_segment_handover")
    void handoverColumns() {
        assertThat(columnsOf(SegmentHandover.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "order_id", "from_segment_id", "to_segment_id", "handover_type",
                "event_time", "location", "quantity", "doc_no", "exception_flag",
                "responsibility_party", "request_id", "remark");
    }

    private static List<String> columnsOf(Class<?> entity) {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        assistant.setCurrentNamespace(entity.getName());
        TableInfo tableInfo = TableInfoHelper.initTableInfo(assistant, entity);
        List<String> columns = new ArrayList<>();
        columns.add(tableInfo.getKeyColumn());
        for (TableFieldInfo field : tableInfo.getFieldList()) {
            columns.add(field.getColumn());
        }
        return columns;
    }
}
