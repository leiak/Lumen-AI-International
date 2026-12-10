package com.lumen.tracking.entity;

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

/** 跟踪域四个实体的「字段 → 列名」推导结果必须与 V49 列清单快照一一对应。 */
class TrackingEntityColumnMappingTest {

    @Test
    @DisplayName("t_tracking_event 实体列名与 V49 快照一致")
    void trackingEventColumns() {
        assertThat(columnsOf(TrackingEvent.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "event_no", "source_type", "source_event_id", "request_id",
                "order_id", "booking_id", "container_no", "business_key",
                "raw_type", "event_type", "event_time", "description", "payload_json",
                "pipeline_status", "normalized_at", "published_at", "discarded_reason",
                "mile_code", "milestone_instance_id", "exception_event_id");
    }

    @Test
    @DisplayName("t_exception_event 实体列名与 V49 快照一致")
    void exceptionEventColumns() {
        assertThat(columnsOf(ExceptionEvent.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "exception_no", "order_id", "tracking_event_id", "source_type", "source_ref",
                "exception_type", "severity", "description", "responsible_party",
                "root_cause", "solution", "customer_notified", "status", "assignee",
                "escalated_level", "sla_first_response_at", "sla_resolve_at",
                "first_responded_at", "resolved_at", "reopened_at", "closed_at");
    }

    @Test
    @DisplayName("t_eta 实体列名与 V49 快照一致")
    void etaColumns() {
        assertThat(columnsOf(Eta.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "related_biz_type", "related_biz_id", "target_event",
                "predicted_at", "previous_predicted_at", "confidence", "source_model",
                "status", "stale_at", "confirmed_at");
    }

    @Test
    @DisplayName("t_milestone_instance 实体列名与 V49 快照一致")
    void milestoneColumns() {
        assertThat(columnsOf(MilestoneInstance.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "order_id", "mile_code", "reached_at", "source_event_id",
                "sla_planned_at", "status");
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
