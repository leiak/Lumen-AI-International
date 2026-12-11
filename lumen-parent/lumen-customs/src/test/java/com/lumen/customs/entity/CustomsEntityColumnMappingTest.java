package com.lumen.customs.entity;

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

/** 报关域六个实体的字段→列名推导结果必须与 V50 列清单一致. */
class CustomsEntityColumnMappingTest {

    @Test
    @DisplayName("t_customs_declaration")
    void declarationColumns() {
        assertThat(columnsOf(CustomsDeclaration.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "declaration_no", "customs_no", "order_id", "booking_id", "bl_no",
                "declaration_type", "trade_mode", "transport_mode", "origin_country",
                "dest_country", "decl_company_id", "consignor_id", "consignee_id",
                "total_decl_value", "total_tax", "currency_code", "exchange_rate",
                "declaration_status", "declare_at", "release_at", "inspection_required",
                "inspection_result", "doc_status", "preclassify_hs_code", "preclassify_result",
                "compliance_checked", "compliance_result", "request_id", "gateway_attempts",
                "last_gateway_error", "remark");
    }

    @Test
    @DisplayName("t_customs_declaration_item")
    void itemColumns() {
        assertThat(columnsOf(CustomsDeclarationItem.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "declaration_id", "item_no", "hs_code", "cargo_name_cn", "cargo_name_en",
                "brand", "model", "specs", "qty", "unit", "unit_price", "total_value",
                "currency_code", "origin_country", "tax_amount", "regulation_doc", "doc_no",
                "regulation_doc_required", "regulation_check_result");
    }

    @Test
    @DisplayName("t_customs_document")
    void documentColumns() {
        assertThat(columnsOf(CustomsDocument.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "declaration_id", "doc_type", "doc_no", "issue_date", "file_id", "verify_status");
    }

    @Test
    @DisplayName("t_hs_code")
    void hsCodeColumns() {
        assertThat(columnsOf(HsCode.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "hs_code", "description_cn", "description_en", "unit", "import_tax_rate",
                "export_tax_rate", "vat_rate", "regulation_doc", "is_dangerous", "is_special",
                "hs_version", "effective_from", "preclassify_flag");
    }

    @Test
    @DisplayName("t_country_region")
    void countryColumns() {
        assertThat(columnsOf(CountryRegion.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "country_code", "country_name_cn", "country_name_en", "region", "timezone",
                "currency_code");
    }

    @Test
    @DisplayName("t_customer_address")
    void addressColumns() {
        assertThat(columnsOf(CustomerAddress.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "customer_id", "address_type", "address_name", "country", "province", "city",
                "address", "contact_name", "contact_phone", "longitude", "latitude", "is_default");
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
