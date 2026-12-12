package com.lumen.procurement.entity;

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

/** 采购供应域六个实体的字段→列名推导结果必须与 V54 列清单一致. */
class ProcurementEntityColumnMappingTest {

    @Test
    @DisplayName("t_purchase_supplier")
    void supplierColumns() {
        assertThat(columnsOf(PurchaseSupplier.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "supplier_no", "name", "contact_name", "contact_phone", "email",
                "category", "supplier_status", "payment_terms", "remark");
    }

    @Test
    @DisplayName("t_purchase_contract")
    void contractColumns() {
        assertThat(columnsOf(PurchaseContract.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "contract_no", "supplier_id", "contract_amount", "currency_code",
                "valid_from", "valid_to", "terms", "contract_status");
    }

    @Test
    @DisplayName("t_purchase_request")
    void requestColumns() {
        assertThat(columnsOf(PurchaseRequest.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "pr_no", "request_id", "requested_by", "req_type", "budget_amount",
                "total_amount", "currency_code", "request_status", "approver_id",
                "decision_at", "decision_reason", "po_id", "remark");
    }

    @Test
    @DisplayName("t_purchase_request_item")
    void requestItemColumns() {
        assertThat(columnsOf(PurchaseRequestItem.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "pr_id", "sku", "item_name", "qty", "unit_price", "amount", "uom");
    }

    @Test
    @DisplayName("t_purchase_order")
    void orderColumns() {
        assertThat(columnsOf(PurchaseOrder.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "po_no", "pr_id", "supplier_id", "contract_id", "po_status",
                "order_amount", "currency_code", "eta", "received_at",
                "cancel_reason", "remark");
    }

    @Test
    @DisplayName("t_purchase_order_item")
    void orderItemColumns() {
        assertThat(columnsOf(PurchaseOrderItem.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "po_id", "sku", "item_name", "qty", "unit_price", "amount",
                "received_qty", "quality_status", "uom", "remark");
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
