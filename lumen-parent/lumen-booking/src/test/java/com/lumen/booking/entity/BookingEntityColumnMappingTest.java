package com.lumen.booking.entity;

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

/**
 * 订舱域六个实体的「字段 → 列名」推导结果必须与 V48 列清单快照一一对应。
 *
 * <p>照 {@code OrderEntityColumnMappingTest} 的口径：用 {@link MybatisConfiguration}
 * 让 mapUnderscoreToCamelCase 与线上一致，让字段名手滑在编译后立刻暴露。
 * 本测试不读 SQL；与真实表列集的闭环由 bootstrap 的 {@code BookingSchemaIT} 负责。
 */
class BookingEntityColumnMappingTest {

    @Test
    @DisplayName("t_booking 实体列名与 V48 快照一致")
    void bookingColumnsMatchV48() {
        assertThat(columnsOf(Booking.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "booking_no", "order_id", "carrier_id", "vessel_name", "voyage_no",
                "origin_port", "dest_port", "etd", "eta",
                "cut_off_at", "vgm_cut_off_at", "si_cut_off_at",
                "customs_cut_off_at", "dgr_cut_off_at",
                "booking_status", "booking_channel", "booking_confirm_no",
                "contract_no", "allocated_space", "space_allocated_qty",
                "request_id", "gateway_attempts", "last_gateway_error",
                "cutoff_flagged_at", "vgm_flagged_at", "si_flagged_at", "customs_flagged_at",
                "booking_by", "remark");
    }

    @Test
    @DisplayName("t_booking_cargo 实体列名与 V48 快照一致")
    void bookingCargoColumnsMatchV48() {
        assertThat(columnsOf(BookingCargo.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "booking_id", "container_no", "seal_no", "container_type_code",
                "qty", "weight_kg", "volume_cbm", "marks", "cargo_desc",
                "is_dangerous", "un_no", "dgr_no",
                "pickup_address_id", "delivery_address_id");
    }

    @Test
    @DisplayName("t_bill_of_lading 实体列名与 V48 快照一致")
    void blColumnsMatchV48() {
        assertThat(columnsOf(BillOfLading.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "bl_no", "booking_id", "order_id", "bl_type",
                "shipper_id", "consignee_id", "notify_party_id", "bl_status",
                "release_type", "freight_term", "is_original_count",
                "settlement_confirmed", "release_authorized_by",
                "issue_date", "issue_place", "released_at", "released_to", "telex_release_at",
                "bl_amend_fee_amount", "amend_reason",
                "total_pkgs", "total_weight", "total_volume",
                "marks_and_nos", "cargo_desc");
    }

    @Test
    @DisplayName("t_bl_cargo 实体列名与 V48 快照一致")
    void blCargoColumnsMatchV48() {
        assertThat(columnsOf(BlCargo.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "bl_id", "marks", "cargo_desc", "pkgs", "pkg_type",
                "weight_kg", "volume_cbm", "hs_code", "cargo_value", "currency_code");
    }

    @Test
    @DisplayName("t_shipping_instruction 实体列名与 V48 快照一致")
    void siColumnsMatchV48() {
        assertThat(columnsOf(ShippingInstruction.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "si_no", "booking_id", "bl_id", "si_status",
                "submit_at", "confirm_at", "reject_reason",
                "vgm_weight_kg", "vgm_method", "vgm_cert_no",
                "ams_no", "ens_no", "afr_no", "isr_no",
                "is_dangerous", "si_completed_at");
    }

    @Test
    @DisplayName("t_container 实体列名与 V48 快照一致")
    void containerColumnsMatchV48() {
        assertThat(columnsOf(Container.class)).containsExactlyInAnyOrder(
                "id", "tenant_id", "created_at", "updated_at", "deleted", "version",
                "container_no", "booking_id", "bl_id", "container_type_code",
                "seal_no", "seal_status", "carrier_id", "vessel_name", "voyage_no",
                "etd", "eta", "atd", "ata", "current_status",
                "gate_in_at", "gate_out_at", "loaded_at", "discharged_at",
                "pickup_address_id", "delivery_address_id");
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
