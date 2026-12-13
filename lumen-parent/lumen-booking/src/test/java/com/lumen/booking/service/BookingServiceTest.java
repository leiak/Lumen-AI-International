package com.lumen.booking.service;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.dto.BookingDtos;
import com.lumen.booking.dto.BookingGatewayDtos.BookingAck;
import com.lumen.booking.entity.Booking;
import com.lumen.booking.entity.BookingCargo;
import com.lumen.booking.mapper.BookingCargoMapper;
import com.lumen.booking.mapper.BookingMapper;
import com.lumen.booking.service.impl.BookingServiceImpl;
import com.lumen.booking.service.impl.DefaultBookingPreCheckHook;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.extension.state.StateMachineException;
import com.lumen.numbering.service.NumberGenerator;
import com.lumen.order.dto.OrderDetailView;
import com.lumen.order.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    @Mock private BookingMapper bookingMapper;
    @Mock private BookingCargoMapper cargoMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private OrderService orderService;
    @Mock private OrderDetailView order;
    @Mock private BookingChannelGateway gateway;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private BookingService service;

    @BeforeEach
    void setUp() {
        // 4.22 的 list 用例要渲染 wrapper 的 SQL 片段，而 lambda 列名解析依赖 MP 表元数据；
        // 纯 Mockito 测试没有 Mapper 注册，须显式初始化（同 BookingEntityColumnMappingTest 的口径）。
        initTableInfo(Booking.class);
        initTableInfo(BookingCargo.class);
        service = new BookingServiceImpl(bookingMapper, cargoMapper, numberGenerator,
                orderService, new DefaultBookingPreCheckHook(), gateway, stateMachineEngine, eventBus);
        org.mockito.Mockito.lenient().when(bookingMapper.update(any(), any())).thenReturn(1);
    }

    private static void initTableInfo(Class<?> entity) {
        com.baomidou.mybatisplus.core.MybatisConfiguration configuration =
                new com.baomidou.mybatisplus.core.MybatisConfiguration();
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, "");
        assistant.setCurrentNamespace(entity.getName());
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, entity);
    }

    @Test
    void create_generatesBkNo_andStartsPending() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000001");

        BookingDtos.View view = service.create(1L, request(false, "REQ-1"));

        assertThat(view.bookingNo()).isEqualTo("BK-20261205-000001");
        assertThat(view.bookingStatus()).isEqualTo("PENDING");
        assertThat(view.requestId()).isEqualTo("REQ-1");
        ArgumentCaptor<Booking> captor = ArgumentCaptor.forClass(Booking.class);
        verify(bookingMapper).insert(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(11L);
        assertThat(captor.getValue().getBookingStatus()).isEqualTo("PENDING");
    }

    @Test
    void create_persistsCargoRows() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("IN_OPERATION");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000002");

        service.create(1L, request(false, "REQ-2"));

        ArgumentCaptor<BookingCargo> captor = ArgumentCaptor.forClass(BookingCargo.class);
        verify(cargoMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(BookingCargo::getContainerNo)
                .containsExactly("MSKU1", "MSKU2");
    }

    @Test
    void create_rejectsUnconfirmedOrder() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("DRAFT");

        assertThatThrownBy(() -> service.create(1L, request(false, "REQ-3")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.ORDER_NOT_CONFIRMED));
    }

    @Test
    void create_dangerousWithoutUnNo_rejected() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");

        assertThatThrownBy(() -> service.create(1L, request(true, "REQ-4")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.DGR_REQUIRED));
    }

    @Test
    void create_duplicateRequestId_rejected() {
        when(orderService.get(11L)).thenReturn(order);
        when(order.orderStatus()).thenReturn("CONFIRMED");
        when(numberGenerator.generate("BK")).thenReturn("BK-20261205-000005");
        when(bookingMapper.insert(any(Booking.class))).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> service.create(1L, request(false, "REQ-5")))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.REQUEST_ID_DUPLICATED));
    }

    @Test
    void submit_callsGatewayOnce() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("PENDING"));
        when(gateway.submit(any())).thenReturn(new BookingAck(true, "SO-1", null));

        BookingDtos.View view = service.submit(1L, 100L);

        assertThat(view.bookingStatus()).isEqualTo("APPLYING");
        assertThat(view.bookingConfirmNo()).isEqualTo("SO-1");
        verify(gateway, times(1)).submit(any());
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    void acknowledge_setsConfirmNo() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("APPLYING"));

        BookingDtos.View view = service.acknowledge(1L, 100L, "SO-2");

        assertThat(view.bookingStatus()).isEqualTo("BOOKED");
        assertThat(view.bookingConfirmNo()).isEqualTo("SO-2");
        verify(eventBus, times(1)).publish(any());
    }

    @Test
    void acknowledge_rejectWithoutConfirmNo_failed() {
        assertThatThrownBy(() -> service.acknowledge(1L, 100L, "  "))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.PARAM_INVALID));
    }

    @Test
    void illegalTransition_returns409() {
        when(bookingMapper.selectOne(any())).thenReturn(booking("PENDING"));
        org.mockito.Mockito.doThrow(new StateMachineException("illegal"))
                .when(stateMachineEngine).assertTransition(any(), any(), any());

        assertThatThrownBy(() -> service.acknowledge(1L, 100L, "SO-3"))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(BookingErrorCode.STATE_TRANSITION_INVALID));
    }

    @Test
    void duplicateRequestId_doesNotRecallGateway() {
        Booking row = booking("APPLYING");
        row.setGatewayAttempts(1);
        when(bookingMapper.selectOne(any())).thenReturn(row);

        service.submit(1L, 100L);

        verify(gateway, times(0)).submit(any());
    }

    /**
     * Iteration 4.22：订舱列表（此前只有 get 与动作方法，管理端列表页无数据源）。
     * 只锁两件事 —— 行映射（含 4.22 新补的船名/港口/截关字段）与过滤条件确实进了 where。
     */
    @Test
    void list_mapsRowsIncludingVesselPortAndCutoff() {
        Booking row = booking("APPLYING");
        row.setVesselName("EVER GIVEN");
        row.setVoyageNo("001E");
        row.setOriginPort("SHA");
        row.setDestPort("LAX");
        row.setCutOffAt(java.time.LocalDateTime.of(2026, 12, 20, 18, 0));
        row.setContractNo("CT-1");
        row.setAllocatedSpace("40HC x 2");
        when(bookingMapper.selectList(any())).thenReturn(List.of(row));
        when(cargoMapper.selectList(any())).thenReturn(List.of());

        List<BookingDtos.View> views = service.list(1L, null, null);

        assertThat(views).hasSize(1);
        BookingDtos.View v = views.get(0);
        assertThat(v.bookingNo()).isEqualTo("BK-20261205-000001");
        assertThat(v.bookingStatus()).isEqualTo("APPLYING");
        assertThat(v.vesselName()).isEqualTo("EVER GIVEN");
        assertThat(v.voyageNo()).isEqualTo("001E");
        assertThat(v.originPort()).isEqualTo("SHA");
        assertThat(v.destPort()).isEqualTo("LAX");
        assertThat(v.cutOffAt()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 20, 18, 0));
        assertThat(v.contractNo()).isEqualTo("CT-1");
        assertThat(v.allocatedSpace()).isEqualTo("40HC x 2");
    }

    /** 不给过滤条件时不往 where 里塞 status / orderId（避免把空串当状态查）。 */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void list_appliesStatusAndOrderIdFiltersOnlyWhenPresent() {
        when(bookingMapper.selectList(any())).thenReturn(List.of());

        service.list(1L, "APPLYING", 11L);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<Booking>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(bookingMapper).selectList(cap.capture());
        var wrapper = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Booking>) cap.getValue();
        // MP 的 eq 把值包成 ISqlSegment 惰性求值，不先渲染 SQL 则 paramNameValuePairs 还是空的。
        assertThat(wrapper.getSqlSegment()).contains("booking_status").contains("order_id");
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "APPLYING", 11L);

        // 空白状态不应进 where：再跑一次只给 tenantId。
        org.mockito.Mockito.clearInvocations(bookingMapper);
        when(bookingMapper.selectList(any())).thenReturn(List.of());
        service.list(1L, "  ", null);
        verify(bookingMapper).selectList(cap.capture());
        var blank = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Booking>) cap.getValue();
        assertThat(blank.getSqlSegment()).doesNotContain("booking_status").doesNotContain("order_id");
        assertThat(blank.getParamNameValuePairs().values()).containsExactly(1L);
    }

    private static Booking booking(String status) {
        Booking row = new Booking();
        row.setId(100L);
        row.setTenantId(1L);
        row.setOrderId(11L);
        row.setBookingNo("BK-20261205-000001");
        row.setRequestId("REQ-1");
        row.setBookingChannel("EMAIL");
        row.setBookingStatus(status);
        row.setGatewayAttempts(0);
        return row;
    }

    private static BookingDtos.CreateRequest request(boolean dangerous, String requestId) {
        return new BookingDtos.CreateRequest(
                11L, 21L, "EVER GIVEN", "001E", "SHA", "LAX",
                LocalDate.now().plusDays(10), LocalDate.now().plusDays(25),
                null, null, null, null, null,
                "EMAIL", "CT-1", requestId, "remark",
                List.of(
                        new BookingDtos.CargoRequest("MSKU1", "S1", "40HC",
                                BigDecimal.ONE, new BigDecimal("20000"), new BigDecimal("60"),
                                "M1", "cargo 1", dangerous, dangerous ? null : "UN1234", "DGR-1"),
                        new BookingDtos.CargoRequest("MSKU2", "S2", "40HC",
                                BigDecimal.ONE, new BigDecimal("21000"), new BigDecimal("61"),
                                "M2", "cargo 2", false, null, null)));
    }
}
