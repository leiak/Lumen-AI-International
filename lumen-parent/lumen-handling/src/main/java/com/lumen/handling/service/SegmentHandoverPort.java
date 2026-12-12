package com.lumen.handling.service;

/** 换装完成回调段交接端口：由 4.17 段域实现，本模块只声明端口避免重复注册 segment.handover.*. */
public interface SegmentHandoverPort {
    /** 换装完成，驱动后段交接（默认日志桩）。 */
    void onTransferred(Long tenantId, Long orderId, Long fromSegmentId, Long toSegmentId, String docNo);
}
