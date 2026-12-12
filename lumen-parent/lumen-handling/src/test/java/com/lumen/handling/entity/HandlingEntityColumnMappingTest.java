package com.lumen.handling.entity;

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

/** 装卸转运域四个实体的字段→列名推导结果必须与 V52 列清单一致. */
class HandlingEntityColumnMappingTest {

    @Test
    @DisplayName("t_transshipment_task")
    void taskColumns() {
        assertThat(columnsOf(TransshipmentTask.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "task_no", "order_id", "from_segment_id", "to_segment_id", "transit_hub_id",
                "ts_mode", "ts_status", "resource_id", "planned_at", "actual_at",
                "request_id", "remark");
    }

    @Test
    @DisplayName("t_handling_order")
    void orderColumns() {
        assertThat(columnsOf(HandlingOrder.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "handling_no", "transshipment_task_id", "work_type", "resource_id",
                "handler_id", "hd_status", "started_at", "completed_at", "remark");
    }

    @Test
    @DisplayName("t_handling_resource")
    void resourceColumns() {
        assertThat(columnsOf(HandlingResource.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "resource_no", "resource_type", "capacity", "transit_hub_id",
                "res_status", "occupied_by", "remark");
    }

    @Test
    @DisplayName("t_transit_hub")
    void hubColumns() {
        assertThat(columnsOf(TransitHub.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "hub_no", "hub_name", "hub_type", "country", "region", "address",
                "capacity", "hub_status");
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
