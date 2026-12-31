package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BlDtos;
import com.lumen.booking.entity.BillOfLading;
import com.lumen.booking.entity.BlCargo;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.mapper.BillOfLadingMapper;
import com.lumen.booking.mapper.BlCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.mapper.ShippingInstructionMapper;
import com.lumen.booking.service.impl.BlServiceImpl;
import com.lumen.booking.service.impl.UnsupportedDocumentHook;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BlServiceTest {

    @Mock private BillOfLadingMapper blMapper;
    @Mock private BlCargoMapper blCargoMapper;
    @Mock private BookingMapper bookingMapper;
    @Mock private ShippingInstructionMapper siMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;
    @Mock private OrderService orderService;

    private BlService service;

    @BeforeEach
    void setUp() {
        service = new BlServiceImpl(blMapper, blCargoMapper, bookingMapper, siMapper,
                numberGenerator, stateMachineEngine, eventBus, new UnsupportedDocumentHook(), orderService);
        lenient().when(blMapper.update(any(), any())).thenReturn(1);
    }

    @Test
    void createDraft_fromBookedBooking() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("BOOKED"));
        when(numberGenerator.generate("BL")).thenReturn("BL-20261205-000001");

        BlDtos.View view = service.createDraft(1L, request());

        assertThat(view.blNo()).isEqualTo("BL-20261205-000001");
        assertThat(view.blStatus()).isEqualTo("DRAFT");
        assertThat(view.orderId()).isEqualTo(11L);
    }

    @Test
    void submit_requiresSiConfirmed() {
        when(blMapper.selectOne(any())).thenReturn(bl("DRAFT", true, null));
        when(bookingMapper.selectOne(any())).thenReturn(booking("BOOKED"));
        when(siMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.submit(1L, 200L))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.SI_NOT_CONFIRMED));
    }

    @Test
    void returnToDraft_byCustomer() {
        when(blMapper.selectOne(any())).thenReturn(bl("PENDING_CONFIRM", true, "ORIGINAL"));

        BlDtos.View view = service.returnToDraft(1L, 200L, "货描有误");

        assertThat(view.blStatus()).isEqualTo("DRAFT");
        assertThat(view.remark()).isEqualTo("货描有误");
    }

    @Test
    void issue_requiresIssueDate() {
        assertThatThrownBy(() -> service.issue(1L, 200L, null))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.PARAM_INVALID));
    }

    @Test
    void release_withoutClearance_rejected() {
        when(blMapper.selectOne(any())).thenReturn(bl("ISSUED", false, "ORIGINAL"));

        assertThatThrownBy(() -> service.release(1L, 200L, "shipper"))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.BL_RELEASE_NOT_CLEARED));
    }

    @Test
    void release_withAuthorization_ok() {
        BillOfLading row = bl("ISSUED", false, "ORIGINAL");
        row.setReleaseAuthorizedBy(99L);
        when(blMapper.selectOne(any())).thenReturn(row);

        BlDtos.View view = service.release(1L, 200L, "shipper");

        assertThat(view.blStatus()).isEqualTo("RELEASED");
    }

    @Test
    void renderDocument_returns501() {
        assertThatThrownBy(() -> service.render(1L, "BL", 200L))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.DOCUMENT_NOT_SUPPORTED));
    }

    @Test
    void listByBooking_returnsRowsWithDocumentFields() {
        BillOfLading row = bl("CONFIRMED", true, "ORIGINAL");
        row.setBlType("ORIGINAL");
        row.setFreightTerm("PREPAID");
        row.setIsOriginalCount(3);
        row.setTotalPkgs(new BigDecimal("10"));
        row.setTotalWeight(new BigDecimal("20000"));
        row.setTotalVolume(new BigDecimal("60"));
        row.setMarksAndNos("MARKS");
        row.setCargoDesc("服装");
        row.setBlAmendFeeAmount(new BigDecimal("50"));
        row.setReleasedTo("shipper");
        when(blMapper.selectList(any())).thenReturn(List.of(row));
        BlCargo c = new BlCargo();
        c.setId(1L);
        c.setTenantId(1L);
        c.setBlId(200L);
        c.setMarks("M");
        c.setCargoDesc("服装");
        c.setPkgs(BigDecimal.TEN);
        c.setPkgType("CTN");
        c.setWeightKg(new BigDecimal("20000"));
        c.setVolumeCbm(new BigDecimal("60"));
        c.setHsCode("8471300000");
        c.setCargoValue(new BigDecimal("1000"));
        c.setCurrencyCode("USD");
        when(blCargoMapper.selectList(any())).thenReturn(List.of(c));

        List<BlDtos.View> views = service.listByBooking(1L, 100L);

        assertThat(views).hasSize(1);
        BlDtos.View v = views.get(0);
        assertThat(v.blNo()).isEqualTo("BL-20261205-000001");
        assertThat(v.blType()).isEqualTo("ORIGINAL");
        assertThat(v.freightTerm()).isEqualTo("PREPAID");
        assertThat(v.originalCopies()).isEqualTo(3);
        assertThat(v.totalPkgs()).isEqualByComparingTo("10");
        assertThat(v.totalWeight()).isEqualByComparingTo("20000");
        assertThat(v.totalVolume()).isEqualByComparingTo("60");
        assertThat(v.marksAndNos()).isEqualTo("MARKS");
        assertThat(v.cargoDesc()).isEqualTo("服装");
        assertThat(v.amendFee()).isEqualByComparingTo("50");
        assertThat(v.releasedTo()).isEqualTo("shipper");
        assertThat(v.cargo()).hasSize(1);
        assertThat(v.cargo().get(0).pkgType()).isEqualTo("CTN");
        assertThat(v.cargo().get(0).weightKg()).isEqualByComparingTo("20000");
        assertThat(v.cargo().get(0).volumeCbm()).isEqualByComparingTo("60");
        assertThat(v.cargo().get(0).cargoValue()).isEqualByComparingTo("1000");
        assertThat(v.cargo().get(0).currencyCode()).isEqualTo("USD");
    }

    @Test
    void listByBooking_emptyReturnsEmptyList() {
        when(blMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.listByBooking(1L, 100L)).isEmpty();
    }

    private static Booking booking(String status) {
        Booking row = new Booking();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(11L);
        row.setBookingStatus(status);
        return row;
    }

    private static BillOfLading bl(String status, boolean cleared, String releaseType) {
        BillOfLading bl = new BillOfLading();
        bl.setId(200L);
        bl.setTenantId(1L);
        bl.setBookingId(100L);
        bl.setOrderId(11L);
        bl.setBlNo("BL-20261205-000001");
        bl.setBlStatus(status);
        bl.setSettlementConfirmed(cleared);
        bl.setReleaseType(releaseType);
        return bl;
    }

    private static BlDtos.CreateRequest request() {
        return new BlDtos.CreateRequest(
                100L, "ORIGINAL", 21L, 22L, 23L, "ORIGINAL", "PREPAID", 3,
                "MARKS", "cargo", BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE,
                List.of(new BlDtos.CargoRequest("M", "cargo", BigDecimal.ONE, "CTN",
                        BigDecimal.TEN, BigDecimal.ONE, "8471300000", BigDecimal.ONE, "USD")));
    }
}
