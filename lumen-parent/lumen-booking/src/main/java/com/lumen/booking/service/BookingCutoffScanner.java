package com.lumen.booking.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.event.BookingEvent;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 截关/截港/VGM/SI/危险品到期扫描. 每类截止只提醒一次（flag CAS）. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingCutoffScanner {

    private static final List<Long> DEFAULT_TENANTS = List.of(1L);

    private final BookingMapper bookingMapper;
    private final EventBus eventBus;
    private final StateMachineEngine stateMachineEngine;

    @Value("${booking.cutoff.scan-ms:300000}")
    private long scanMs;

    @Scheduled(fixedDelayString = "${booking.cutoff.scan-ms:300000}")
    public void scheduledScan() {
        scan();
    }

    /** IT 以「调度线程」口径直接调用：进入前清空上下文，方法内部逐租户设置并恢复. */
    @Transactional
    public void scan() {
        Long saved = TenantContext.get();
        try {
            for (Long tenant : DEFAULT_TENANTS) {
                TenantContext.set(tenant);
                scanTenant(tenant);
            }
        } finally {
            if (saved == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(saved);
            }
        }
    }

    private void scanTenant(Long tenantId) {
        LocalDateTime now = LocalDateTime.now();
        List<Booking> rows = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getTenantId, tenantId)
                .in(Booking::getBookingStatus, "ALLOCATED", "CUTOFF_PASSED"));
        for (Booking row : rows) {
            try {
                scanRow(row, now);
            } catch (Exception e) {
                log.warn("订舱截关扫描单行失败: bookingId={}, reason={}", row.getId(), e.getMessage());
            }
        }
    }

    private void scanRow(Booking row, LocalDateTime now) {
        check(row, "cut_off", row.getCutOffAt(), row.getCutoffFlaggedAt(), now);
        check(row, "vgm", row.getVgmCutOffAt(), row.getVgmFlaggedAt(), now);
        check(row, "si", row.getSiCutOffAt(), row.getSiFlaggedAt(), now);
        check(row, "customs", row.getCustomsCutOffAt(), row.getCustomsFlaggedAt(), now);
        check(row, "dgr", row.getDgrCutOffAt(), row.getVgmFlaggedAt(), now);
    }

    private void check(Booking row, String type, LocalDateTime deadline,
                       LocalDateTime flaggedAt, LocalDateTime now) {
        if (deadline == null || !now.isAfter(deadline) || flaggedAt != null) {
            return;
        }
        if (!flag(row, type)) {
            return;
        }
        if ("cut_off".equals(type) && "ALLOCATED".equals(row.getBookingStatus())) {
            try {
                stateMachineEngine.assertTransition("BOOKING", "ALLOCATED", "CUTOFF_PASSED");
                Booking update = new Booking();
                update.setBookingStatus("CUTOFF_PASSED");
                bookingMapper.update(update, new LambdaUpdateWrapper<Booking>()
                        .eq(Booking::getTenantId, row.getTenantId())
                        .eq(Booking::getId, row.getId())
                        .eq(Booking::getBookingStatus, "ALLOCATED"));
                row.setBookingStatus("CUTOFF_PASSED");
            } catch (RuntimeException e) {
                log.warn("截关状态推进失败: bookingId={}", row.getId());
            }
        }
        eventBus.publish(BookingEvent.of(BookingEvent.CUTOFF_PASSED,
                row.getTenantId(), row.getId(), row.getOrderId(), type));
    }

    /** 用对应 flag 列为 NULL 做 CAS；重复扫描不会重复发事件. */
    private boolean flag(Booking row, String type) {
        Booking update = new Booking();
        LambdaUpdateWrapper<Booking> wrapper = new LambdaUpdateWrapper<Booking>()
                .eq(Booking::getTenantId, row.getTenantId())
                .eq(Booking::getId, row.getId());
        switch (type) {
            case "cut_off" -> {
                update.setCutoffFlaggedAt(LocalDateTime.now());
                wrapper.isNull(Booking::getCutoffFlaggedAt);
                row.setCutoffFlaggedAt(update.getCutoffFlaggedAt());
            }
            case "vgm" -> {
                update.setVgmFlaggedAt(LocalDateTime.now());
                wrapper.isNull(Booking::getVgmFlaggedAt);
                row.setVgmFlaggedAt(update.getVgmFlaggedAt());
            }
            case "si" -> {
                update.setSiFlaggedAt(LocalDateTime.now());
                wrapper.isNull(Booking::getSiFlaggedAt);
                row.setSiFlaggedAt(update.getSiFlaggedAt());
            }
            case "customs" -> {
                update.setCustomsFlaggedAt(LocalDateTime.now());
                wrapper.isNull(Booking::getCustomsFlaggedAt);
                row.setCustomsFlaggedAt(update.getCustomsFlaggedAt());
            }
            case "dgr" -> {
                // V48 只有四个 flag 列；危险品提前期与 VGM 共用 vgm_flagged_at。
                update.setVgmFlaggedAt(LocalDateTime.now());
                wrapper.isNull(Booking::getVgmFlaggedAt);
                row.setVgmFlaggedAt(update.getVgmFlaggedAt());
            }
            default -> throw new IllegalArgumentException("unknown cutoff type: " + type);
        }
        return bookingMapper.update(update, wrapper) > 0;
    }
}
