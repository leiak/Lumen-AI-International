package com.lumen.booking.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 订舱创建/视图 DTO. */
public final class BookingDtos {
    private BookingDtos() {}

    public record CreateRequest(
            Long orderId,
            Long carrierId,
            String vesselName,
            String voyageNo,
            String originPort,
            String destPort,
            LocalDate etd,
            LocalDate eta,
            LocalDateTime cutOffAt,
            LocalDateTime vgmCutOffAt,
            LocalDateTime siCutOffAt,
            LocalDateTime customsCutOffAt,
            LocalDateTime dgrCutOffAt,
            String bookingChannel,
            String contractNo,
            String requestId,
            String remark,
            List<CargoRequest> cargo
    ) {}

    public record CargoRequest(
            String containerNo,
            String sealNo,
            String containerTypeCode,
            BigDecimal qty,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            String marks,
            String cargoDesc,
            Boolean isDangerous,
            String unNo,
            String dgrNo
    ) {}

    /**
     * 订舱单视图。
     *
     * <p>Iteration 4.22 追加 {@code vesselName / voyageNo / originPort / destPort /
     * cutOffAt / contractNo / allocatedSpace} 七个字段：管理端详情页要展示船名航次、
     * 起运/目的港与截关时间，而原 View 只有编号/状态/ETD/ETA，页面无处取值。
     * 纯追加，不改既有字段语义。
     *
     * <p>Iteration 4.58 末尾再追加 {@code vgmCutOffAt / siCutOffAt / customsCutOffAt /
     * dgrCutOffAt / gatewayAttempts / lastGatewayError} 六个字段：管理端详情页需要展示
     * VGM/SI/报关/危申报截关与渠道外发尝试/最近错误，这些字段已落库但此前 View 未暴露。
     * 同样纯追加在末尾，不改既有字段顺序与语义（导出 18 列不受影响）。
     */
    public record View(
            Long id,
            String bookingNo,
            Long orderId,
            Long carrierId,
            String bookingStatus,
            String bookingChannel,
            String bookingConfirmNo,
            String requestId,
            LocalDate etd,
            LocalDate eta,
            String remark,
            String vesselName,
            String voyageNo,
            String originPort,
            String destPort,
            LocalDateTime cutOffAt,
            String contractNo,
            String allocatedSpace,
            List<CargoView> cargo,
            LocalDateTime vgmCutOffAt,
            LocalDateTime siCutOffAt,
            LocalDateTime customsCutOffAt,
            LocalDateTime dgrCutOffAt,
            Integer gatewayAttempts,
            String lastGatewayError
    ) {}

    public record CargoView(
            Long id,
            String containerNo,
            String containerTypeCode,
            BigDecimal qty,
            BigDecimal weightKg,
            BigDecimal volumeCbm,
            String cargoDesc,
            Boolean isDangerous,
            String unNo
    ) {}
}
