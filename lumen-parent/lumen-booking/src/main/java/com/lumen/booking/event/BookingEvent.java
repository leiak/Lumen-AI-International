package com.lumen.booking.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.extension.outbox.DomainEvent;
import lombok.Getter;

/**
 * 订舱域事件家族：共用字段与构造器，每个 eventType 一个子类。
 *
 * <p>单类多键会撞 bootstrap 的 OutboxEventTypeRegistryTest 逐键断言，故必须一键一类。
 * T3 先落 7 个订舱事件，T7 再补齐 BL / SI / CONTAINER 事件并全量注册。
 */
@Getter
public abstract class BookingEvent extends DomainEvent {
    public static final String SUBMITTED = "booking.submitted";
    public static final String ACKNOWLEDGED = "booking.acknowledged";
    public static final String CONFIRMED = "booking.confirmed";
    public static final String ALLOCATED = "booking.allocated";
    public static final String RETURNED = "booking.returned";
    public static final String AMENDED = "booking.amended";
    public static final String CANCELLED = "booking.cancelled";
    public static final String BL_PENDING_CONFIRM = "bl.pending_confirm";
    public static final String BL_CONFIRMED = "bl.confirmed";
    public static final String BL_RETURNED = "bl.returned";
    public static final String BL_AMENDED = "bl.amended";
    public static final String BL_ISSUED = "bl.issued";
    public static final String BL_RELEASED = "bl.released";
    public static final String BL_TELEX_RELEASE = "bl.telex_release";
    public static final String BL_VOIDED = "bl.voided";
    public static final String SI_SUBMITTED = "si.submitted";
    public static final String SI_CONFIRMED = "si.confirmed";
    public static final String SI_REJECTED = "si.rejected";
    public static final String SI_COMPLETED = "si.completed";

    private final Long tenantId;
    private final Long bookingId;
    private final Long orderId;
    private final String reason;

    protected BookingEvent(Long tenantId, Long bookingId, Long orderId, String reason) {
        this.tenantId = tenantId;
        this.bookingId = bookingId;
        this.orderId = orderId;
        this.reason = reason;
    }

    public static BookingEvent of(String eventType, Long tenantId, Long bookingId,
                                  Long orderId, String reason) {
        return switch (eventType) {
            case SUBMITTED -> new Submitted(tenantId, bookingId, orderId, reason);
            case ACKNOWLEDGED -> new Acknowledged(tenantId, bookingId, orderId, reason);
            case CONFIRMED -> new Confirmed(tenantId, bookingId, orderId, reason);
            case ALLOCATED -> new Allocated(tenantId, bookingId, orderId, reason);
            case RETURNED -> new Returned(tenantId, bookingId, orderId, reason);
            case AMENDED -> new Amended(tenantId, bookingId, orderId, reason);
            case CANCELLED -> new Cancelled(tenantId, bookingId, orderId, reason);
            case BL_PENDING_CONFIRM -> new BlPendingConfirm(tenantId, bookingId, orderId, reason);
            case BL_CONFIRMED -> new BlConfirmed(tenantId, bookingId, orderId, reason);
            case BL_RETURNED -> new BlReturned(tenantId, bookingId, orderId, reason);
            case BL_AMENDED -> new BlAmended(tenantId, bookingId, orderId, reason);
            case BL_ISSUED -> new BlIssued(tenantId, bookingId, orderId, reason);
            case BL_RELEASED -> new BlReleased(tenantId, bookingId, orderId, reason);
            case BL_TELEX_RELEASE -> new BlTelexRelease(tenantId, bookingId, orderId, reason);
            case BL_VOIDED -> new BlVoided(tenantId, bookingId, orderId, reason);
            case SI_SUBMITTED -> new SiSubmitted(tenantId, bookingId, orderId, reason);
            case SI_CONFIRMED -> new SiConfirmed(tenantId, bookingId, orderId, reason);
            case SI_REJECTED -> new SiRejected(tenantId, bookingId, orderId, reason);
            case SI_COMPLETED -> new SiCompleted(tenantId, bookingId, orderId, reason);
            default -> throw new BookingException(BookingErrorCode.PARAM_INVALID,
                    "Unknown booking event type: " + eventType);
        };
    }

    @Override public String aggregateType() { return "BOOKING"; }
    @Override public String aggregateId() { return String.valueOf(bookingId); }
    @Override public Long tenantId() { return tenantId; }

    private abstract static class Common extends BookingEvent {
        protected Common(Long tenantId, Long bookingId, Long orderId, String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
    }

    public static class Submitted extends Common {
        @JsonCreator
        public Submitted(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return SUBMITTED; }
    }

    public static class Acknowledged extends Common {
        @JsonCreator
        public Acknowledged(@JsonProperty("tenantId") Long tenantId,
                            @JsonProperty("bookingId") Long bookingId,
                            @JsonProperty("orderId") Long orderId,
                            @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return ACKNOWLEDGED; }
    }

    public static class Confirmed extends Common {
        @JsonCreator
        public Confirmed(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONFIRMED; }
    }

    public static class Allocated extends Common {
        @JsonCreator
        public Allocated(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return ALLOCATED; }
    }

    public static class Returned extends Common {
        @JsonCreator
        public Returned(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("bookingId") Long bookingId,
                        @JsonProperty("orderId") Long orderId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return RETURNED; }
    }

    public static class Amended extends Common {
        @JsonCreator
        public Amended(@JsonProperty("tenantId") Long tenantId,
                       @JsonProperty("bookingId") Long bookingId,
                       @JsonProperty("orderId") Long orderId,
                       @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return AMENDED; }
    }

    public static class Cancelled extends Common {
        @JsonCreator
        public Cancelled(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CANCELLED; }
    }

    public static class BlPendingConfirm extends Common {
        @JsonCreator
        public BlPendingConfirm(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("bookingId") Long bookingId,
                                @JsonProperty("orderId") Long orderId,
                                @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_PENDING_CONFIRM; }
    }

    public static class BlConfirmed extends Common {
        @JsonCreator
        public BlConfirmed(@JsonProperty("tenantId") Long tenantId,
                           @JsonProperty("bookingId") Long bookingId,
                           @JsonProperty("orderId") Long orderId,
                           @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_CONFIRMED; }
    }

    public static class BlReturned extends Common {
        @JsonCreator
        public BlReturned(@JsonProperty("tenantId") Long tenantId,
                          @JsonProperty("bookingId") Long bookingId,
                          @JsonProperty("orderId") Long orderId,
                          @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_RETURNED; }
    }

    public static class BlAmended extends Common {
        @JsonCreator
        public BlAmended(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_AMENDED; }
    }

    public static class BlIssued extends Common {
        @JsonCreator
        public BlIssued(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("bookingId") Long bookingId,
                        @JsonProperty("orderId") Long orderId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_ISSUED; }
    }

    public static class BlReleased extends Common {
        @JsonCreator
        public BlReleased(@JsonProperty("tenantId") Long tenantId,
                          @JsonProperty("bookingId") Long bookingId,
                          @JsonProperty("orderId") Long orderId,
                          @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_RELEASED; }
    }

    public static class BlTelexRelease extends Common {
        @JsonCreator
        public BlTelexRelease(@JsonProperty("tenantId") Long tenantId,
                              @JsonProperty("bookingId") Long bookingId,
                              @JsonProperty("orderId") Long orderId,
                              @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_TELEX_RELEASE; }
    }

    public static class BlVoided extends Common {
        @JsonCreator
        public BlVoided(@JsonProperty("tenantId") Long tenantId,
                        @JsonProperty("bookingId") Long bookingId,
                        @JsonProperty("orderId") Long orderId,
                        @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return BL_VOIDED; }
    }

    public static class SiSubmitted extends Common {
        @JsonCreator
        public SiSubmitted(@JsonProperty("tenantId") Long tenantId,
                           @JsonProperty("bookingId") Long bookingId,
                           @JsonProperty("orderId") Long orderId,
                           @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return SI_SUBMITTED; }
    }

    public static class SiConfirmed extends Common {
        @JsonCreator
        public SiConfirmed(@JsonProperty("tenantId") Long tenantId,
                           @JsonProperty("bookingId") Long bookingId,
                           @JsonProperty("orderId") Long orderId,
                           @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return SI_CONFIRMED; }
    }

    public static class SiRejected extends Common {
        @JsonCreator
        public SiRejected(@JsonProperty("tenantId") Long tenantId,
                          @JsonProperty("bookingId") Long bookingId,
                          @JsonProperty("orderId") Long orderId,
                          @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return SI_REJECTED; }
    }

    public static class SiCompleted extends Common {
        @JsonCreator
        public SiCompleted(@JsonProperty("tenantId") Long tenantId,
                           @JsonProperty("bookingId") Long bookingId,
                           @JsonProperty("orderId") Long orderId,
                           @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return SI_COMPLETED; }
    }
}
