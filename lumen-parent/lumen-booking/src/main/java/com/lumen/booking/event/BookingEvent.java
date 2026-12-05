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
    public static final String CONTAINER_PICKED = "container.picked";
    public static final String CONTAINER_STUFFED = "container.stuffed";
    public static final String CONTAINER_GATED_IN = "container.gated_in";
    public static final String CONTAINER_LOADED = "container.loaded";
    public static final String CONTAINER_DEPARTED = "container.departed";
    public static final String CONTAINER_ARRIVED = "container.arrived";
    public static final String CONTAINER_DELIVERED_OUT = "container.delivered_out";
    public static final String CONTAINER_DELIVERED = "container.delivered";
    public static final String CONTAINER_EXCEPTION = "container.exception";
    public static final String MILESTONE_REACHED = "milestone.reached";
    public static final String CUTOFF_PASSED = "booking.cutoff_passed";
    public static final String LOADED = "booking.loaded";
    public static final String COMPLETED = "booking.completed";
    public static final String IN_TRANSIT = "booking.in_transit";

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
            case CONTAINER_PICKED -> new ContainerPicked(tenantId, bookingId, orderId, reason);
            case CONTAINER_STUFFED -> new ContainerStuffed(tenantId, bookingId, orderId, reason);
            case CONTAINER_GATED_IN -> new ContainerGatedIn(tenantId, bookingId, orderId, reason);
            case CONTAINER_LOADED -> new ContainerLoaded(tenantId, bookingId, orderId, reason);
            case CONTAINER_DEPARTED -> new ContainerDeparted(tenantId, bookingId, orderId, reason);
            case CONTAINER_ARRIVED -> new ContainerArrived(tenantId, bookingId, orderId, reason);
            case CONTAINER_DELIVERED_OUT -> new ContainerDeliveredOut(tenantId, bookingId, orderId, reason);
            case CONTAINER_DELIVERED -> new ContainerDelivered(tenantId, bookingId, orderId, reason);
            case CONTAINER_EXCEPTION -> new ContainerException(tenantId, bookingId, orderId, reason);
            case MILESTONE_REACHED -> new MilestoneReached(tenantId, bookingId, orderId, reason);
            case CUTOFF_PASSED -> new CutoffPassed(tenantId, bookingId, orderId, reason);
            case LOADED -> new Loaded(tenantId, bookingId, orderId, reason);
            case COMPLETED -> new Completed(tenantId, bookingId, orderId, reason);
            case IN_TRANSIT -> new InTransit(tenantId, bookingId, orderId, reason);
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

    public static class ContainerPicked extends Common {
        @JsonCreator
        public ContainerPicked(@JsonProperty("tenantId") Long tenantId,
                               @JsonProperty("bookingId") Long bookingId,
                               @JsonProperty("orderId") Long orderId,
                               @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_PICKED; }
    }

    public static class ContainerStuffed extends Common {
        @JsonCreator
        public ContainerStuffed(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("bookingId") Long bookingId,
                                @JsonProperty("orderId") Long orderId,
                                @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_STUFFED; }
    }

    public static class ContainerGatedIn extends Common {
        @JsonCreator
        public ContainerGatedIn(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("bookingId") Long bookingId,
                                @JsonProperty("orderId") Long orderId,
                                @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_GATED_IN; }
    }

    public static class ContainerLoaded extends Common {
        @JsonCreator
        public ContainerLoaded(@JsonProperty("tenantId") Long tenantId,
                               @JsonProperty("bookingId") Long bookingId,
                               @JsonProperty("orderId") Long orderId,
                               @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_LOADED; }
    }

    public static class ContainerDeparted extends Common {
        @JsonCreator
        public ContainerDeparted(@JsonProperty("tenantId") Long tenantId,
                                 @JsonProperty("bookingId") Long bookingId,
                                 @JsonProperty("orderId") Long orderId,
                                 @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_DEPARTED; }
    }

    public static class ContainerArrived extends Common {
        @JsonCreator
        public ContainerArrived(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("bookingId") Long bookingId,
                                @JsonProperty("orderId") Long orderId,
                                @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_ARRIVED; }
    }

    public static class ContainerDeliveredOut extends Common {
        @JsonCreator
        public ContainerDeliveredOut(@JsonProperty("tenantId") Long tenantId,
                                     @JsonProperty("bookingId") Long bookingId,
                                     @JsonProperty("orderId") Long orderId,
                                     @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_DELIVERED_OUT; }
    }

    public static class ContainerDelivered extends Common {
        @JsonCreator
        public ContainerDelivered(@JsonProperty("tenantId") Long tenantId,
                                  @JsonProperty("bookingId") Long bookingId,
                                  @JsonProperty("orderId") Long orderId,
                                  @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_DELIVERED; }
    }

    public static class ContainerException extends Common {
        @JsonCreator
        public ContainerException(@JsonProperty("tenantId") Long tenantId,
                                  @JsonProperty("bookingId") Long bookingId,
                                  @JsonProperty("orderId") Long orderId,
                                  @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CONTAINER_EXCEPTION; }
    }

    public static class MilestoneReached extends Common {
        @JsonCreator
        public MilestoneReached(@JsonProperty("tenantId") Long tenantId,
                                @JsonProperty("bookingId") Long bookingId,
                                @JsonProperty("orderId") Long orderId,
                                @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return MILESTONE_REACHED; }
    }

    public static class CutoffPassed extends Common {
        @JsonCreator
        public CutoffPassed(@JsonProperty("tenantId") Long tenantId,
                            @JsonProperty("bookingId") Long bookingId,
                            @JsonProperty("orderId") Long orderId,
                            @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return CUTOFF_PASSED; }
    }

    public static class Loaded extends Common {
        @JsonCreator
        public Loaded(@JsonProperty("tenantId") Long tenantId,
                      @JsonProperty("bookingId") Long bookingId,
                      @JsonProperty("orderId") Long orderId,
                      @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return LOADED; }
    }

    public static class Completed extends Common {
        @JsonCreator
        public Completed(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return COMPLETED; }
    }

    public static class InTransit extends Common {
        @JsonCreator
        public InTransit(@JsonProperty("tenantId") Long tenantId,
                         @JsonProperty("bookingId") Long bookingId,
                         @JsonProperty("orderId") Long orderId,
                         @JsonProperty("reason") String reason) {
            super(tenantId, bookingId, orderId, reason);
        }
        @Override public String eventType() { return IN_TRANSIT; }
    }
}
