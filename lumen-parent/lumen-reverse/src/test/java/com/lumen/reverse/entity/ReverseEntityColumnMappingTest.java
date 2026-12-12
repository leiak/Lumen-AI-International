package com.lumen.reverse.entity;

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

/** 逆向物流域四个实体的字段→列名推导结果必须与 V53 列清单一致. */
class ReverseEntityColumnMappingTest {

    @Test
    @DisplayName("t_return_request")
    void requestColumns() {
        assertThat(columnsOf(ReturnRequest.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "return_no", "request_id", "customer_id", "order_id", "return_type",
                "reason", "reason_code", "return_qty", "received_value", "request_status",
                "approver_id", "decision_at", "return_order_id");
    }

    @Test
    @DisplayName("t_return_order")
    void orderColumns() {
        assertThat(columnsOf(ReturnOrder.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "return_order_no", "request_ref", "origin_type", "from_warehouse_id",
                "to_warehouse_id", "carrier_id", "return_order_status",
                "return_freight", "refund_amount");
    }

    @Test
    @DisplayName("t_return_order_item")
    void itemColumns() {
        assertThat(columnsOf(ReturnOrderItem.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "return_order_id", "sku", "qty", "batch_no", "disposition", "processed_qty");
    }

    @Test
    @DisplayName("t_return_inspection")
    void inspectionColumns() {
        assertThat(columnsOf(ReturnInspection.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "return_order_id", "inspected_by", "result", "disposition", "remark");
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
