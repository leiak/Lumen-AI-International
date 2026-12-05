package com.lumen.booking.service.impl;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.service.BookingPreCheckHook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** EP-3 默认实现：危险品必填 + 数量/重量/体积非负 + 非阻塞告警. */
@Component
public class DefaultBookingPreCheckHook implements BookingPreCheckHook {

    @Value("${booking.dgr_lead_days:3}")
    private int dgrLeadDays;

    @Override
    public List<String> validate(BookingContext context) {
        List<String> warnings = new ArrayList<>();
        if (context.cargo() == null || context.cargo().isEmpty()) {
            throw new BookingException(BookingErrorCode.CARGO_INVALID, "订舱货物明细不能为空");
        }
        for (Cargo cargo : context.cargo()) {
            if (cargo.qty() != null && cargo.qty().compareTo(BigDecimal.ZERO) < 0
                    || cargo.weightKg() != null && cargo.weightKg().compareTo(BigDecimal.ZERO) < 0
                    || cargo.volumeCbm() != null && cargo.volumeCbm().compareTo(BigDecimal.ZERO) < 0) {
                throw new BookingException(BookingErrorCode.CARGO_INVALID, "件数/重量/体积不能为负");
            }
            if (!Boolean.TRUE.equals(cargo.isDangerous())) {
                continue;
            }
            if (isBlank(cargo.unNo()) || isBlank(cargo.dgrNo())) {
                throw new BookingException(BookingErrorCode.DGR_REQUIRED);
            }
            if (context.etd() != null && context.etd().minusDays(dgrLeadDays).isBefore(java.time.LocalDate.now())) {
                warnings.add("危险品申报已过提前期 " + dgrLeadDays + " 天");
            }
        }
        return warnings;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
