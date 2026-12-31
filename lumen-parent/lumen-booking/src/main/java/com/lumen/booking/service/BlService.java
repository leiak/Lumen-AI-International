package com.lumen.booking.service;

import com.lumen.booking.dto.BlDtos;

import java.time.LocalDate;

/** 提单服务. */
public interface BlService {
    BlDtos.View get(Long tenantId, Long blId);

    /** 4.59：按订舱列提单（id 倒序，新→旧）。 */
    java.util.List<BlDtos.View> listByBooking(Long tenantId, Long bookingId);

    /** 客户视图：customerId 只从 JWT 取，跨客户一律 CUSTOMER_MISMATCH. */
    BlDtos.View getOwned(Long tenantId, Long blId, Long customerId);

    BlDtos.View createDraft(Long tenantId, BlDtos.CreateRequest request);
    BlDtos.View submit(Long tenantId, Long blId);
    BlDtos.View confirm(Long tenantId, Long blId);
    BlDtos.View returnToDraft(Long tenantId, Long blId, String reason);
    BlDtos.View amend(Long tenantId, Long blId, String reason, java.math.BigDecimal fee);
    BlDtos.View issue(Long tenantId, Long blId, LocalDate issueDate);
    BlDtos.View release(Long tenantId, Long blId, String releasedTo);
    BlDtos.View telexRelease(Long tenantId, Long blId, Long authorizedBy);
    BlDtos.View voidBl(Long tenantId, Long blId, String reason);
    byte[] render(Long tenantId, String documentType, Long documentId);
}
