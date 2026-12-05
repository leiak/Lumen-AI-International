package com.lumen.booking.service;

import java.time.LocalDate;
import java.util.List;

/** EP-3: 订舱前校验扩展点. 后续危险品/冷链专项规则可替换默认实现. */
public interface BookingPreCheckHook {

    /** 返回非阻塞告警；硬校验失败直接抛 BookingException. */
    List<String> validate(BookingContext context);

    record BookingContext(
            Long tenantId,
            Long orderId,
            Long carrierId,
            LocalDate etd,
            List<Cargo> cargo
    ) {}

    record Cargo(
            String containerNo,
            String containerTypeCode,
            java.math.BigDecimal qty,
            java.math.BigDecimal weightKg,
            java.math.BigDecimal volumeCbm,
            Boolean isDangerous,
            String unNo,
            String dgrNo
    ) {}
}
