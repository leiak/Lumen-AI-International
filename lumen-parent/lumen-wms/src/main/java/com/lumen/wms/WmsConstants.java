package com.lumen.wms;

public final class WmsConstants {
    private WmsConstants() {}

    // State machines
    public static final String SM_INBOUND    = "WMS_INBOUND";
    public static final String SM_OUTBOUND   = "WMS_OUTBOUND";
    public static final String SM_ADJUST     = "WMS_INV_ADJUST";
    public static final String SM_LOCATION   = "WMS_LOCATION";

    // Inbound statuses
    public static final String INB_DRAFT              = "DRAFT";
    public static final String INB_PENDING_APPROVAL   = "PENDING_APPROVAL";
    public static final String INB_RECEIVING          = "RECEIVING";
    public static final String INB_PUTAWAY            = "PUTAWAY";
    public static final String INB_DONE               = "DONE";
    public static final String INB_CANCELLED          = "CANCELLED";

    // Outbound statuses
    public static final String OUT_DRAFT              = "DRAFT";
    public static final String OUT_PENDING_APPROVAL   = "PENDING_APPROVAL";
    public static final String OUT_PICKING            = "PICKING";
    public static final String OUT_REVIEW             = "REVIEW";
    public static final String OUT_SHIPPED            = "SHIPPED";
    public static final String OUT_DONE               = "DONE";
    public static final String OUT_CANCELLED          = "CANCELLED";

    // Adjust statuses
    public static final String ADJ_DRAFT              = "DRAFT";
    public static final String ADJ_PENDING_APPROVAL   = "PENDING_APPROVAL";
    public static final String ADJ_APPROVED           = "APPROVED";
    public static final String ADJ_DONE               = "DONE";
    public static final String ADJ_REJECTED           = "REJECTED";
    public static final String ADJ_CANCELLED          = "CANCELLED";

    // Location statuses
    public static final String LOC_ACTIVE             = "ACTIVE";
    public static final String LOC_FROZEN             = "FROZEN";
    public static final String LOC_DISABLED           = "DISABLED";

    // Biz types for approval_record binding
    public static final String BIZ_INBOUND   = "WMS_INBOUND";
    public static final String BIZ_OUTBOUND  = "WMS_OUTBOUND";
    public static final String BIZ_ADJUST    = "WMS_INV_ADJUST";

    // Events published to t_event_outbox
    public static final String EVT_INB_STATE_CHANGED   = "WMS_INBOUND_STATE_CHANGED";
    public static final String EVT_OUT_STATE_CHANGED   = "WMS_OUTBOUND_STATE_CHANGED";
    public static final String EVT_ADJ_STATE_CHANGED   = "WMS_INV_ADJUST_STATE_CHANGED";
    public static final String EVT_LOC_STATE_CHANGED   = "WMS_LOCATION_STATE_CHANGED";
    public static final String EVT_INVENTORY_MOVED     = "WMS_INVENTORY_MOVED";
    public static final String EVT_THRESHOLD_EVAL      = "WMS_THRESHOLD_EVALUATED";

    // ---- 4.54 库内作业 ----
    // State machines
    public static final String SM_MOVE         = "WMS_MOVE";
    public static final String SM_STOCK_COUNT  = "WMS_STOCK_COUNT";
    public static final String SM_PICK_WAVE    = "WMS_PICK_WAVE";

    // Move statuses
    public static final String MOVE_DRAFT      = "DRAFT";
    public static final String MOVE_DONE       = "DONE";
    public static final String MOVE_CANCELLED  = "CANCELLED";

    // Stock count statuses
    public static final String COUNT_DRAFT      = "DRAFT";
    public static final String COUNT_COUNTING   = "COUNTING";
    public static final String COUNT_SUBMITTED  = "SUBMITTED";
    public static final String COUNT_ADJUSTED   = "ADJUSTED";
    public static final String COUNT_CLOSED     = "CLOSED";
    public static final String COUNT_CANCELLED  = "CANCELLED";

    // Pick wave statuses
    public static final String WAVE_PENDING    = "PENDING";
    public static final String WAVE_PICKING    = "PICKING";
    public static final String WAVE_COMPLETED  = "COMPLETED";
    public static final String WAVE_CANCELLED  = "CANCELLED";

    // Pick task statuses
    public static final String TASK_PENDING    = "PENDING";
    public static final String TASK_PICKING    = "PICKING";
    public static final String TASK_PICKED     = "PICKED";
    public static final String TASK_CANCELLED  = "CANCELLED";

    // Numbering rule codes
    public static final String NO_WAVE         = "WMS_WAVE";
    public static final String NO_MOVE         = "WMS_MOVE";
    public static final String NO_COUNT        = "WMS_COUNT";

    // Outbox event type keys (WmsOperationEvent)
    public static final String EVT_WMS_WAVE_COMPLETED = "wms.wave.completed";
    public static final String EVT_WMS_MOVE_COMPLETED = "wms.move.completed";
    public static final String EVT_WMS_COUNT_ADJUSTED = "wms.count.adjusted";
}
