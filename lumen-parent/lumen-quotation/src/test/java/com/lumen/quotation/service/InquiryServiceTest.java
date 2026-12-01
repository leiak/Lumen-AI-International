package com.lumen.quotation.service;

import com.lumen.numbering.service.NumberGenerator;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.dto.InquiryDtos;
import com.lumen.quotation.entity.Inquiry;
import com.lumen.quotation.entity.InquiryCargo;
import com.lumen.quotation.mapper.InquiryCargoMapper;
import com.lumen.quotation.mapper.InquiryMapper;
import com.lumen.quotation.service.impl.InquiryServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("InquiryService")
class InquiryServiceTest {

    @Mock private InquiryMapper inquiryMapper;
    @Mock private InquiryCargoMapper cargoMapper;
    @Mock private NumberGenerator numberGenerator;
    @InjectMocks private InquiryServiceImpl service;

    @Test
    @DisplayName("create: 生成 INQ 单号, 初态 PENDING_ASSIGN, SLA = now+3h")
    void create_generatesInqNo_andStartsPendingAssign() {
        when(numberGenerator.generate("INQ")).thenReturn("INQ-20261201-000001");
        LocalDateTime before = LocalDateTime.now();

        InquiryDtos.View view = service.create(1L, request(List.of(cargo("货A"))));

        ArgumentCaptor<Inquiry> captor = ArgumentCaptor.forClass(Inquiry.class);
        verify(inquiryMapper).insert(captor.capture());
        Inquiry row = captor.getValue();
        assertThat(row.getInquiryNo()).isEqualTo("INQ-20261201-000001");
        assertThat(row.getInquiryStatus()).isEqualTo("PENDING_ASSIGN");
        assertThat(row.getTenantId()).isEqualTo(1L);
        assertThat(row.getSlaDueAt()).isBetween(before.plusHours(3).minusMinutes(1),
                                                LocalDateTime.now().plusHours(3).plusMinutes(1));
        assertThat(view.inquiryNo()).isEqualTo("INQ-20261201-000001");
    }

    @Test
    @DisplayName("create: 货物明细同事务写入且带主表 id")
    void create_persistsCargoRows() {
        when(numberGenerator.generate("INQ")).thenReturn("INQ-20261201-000002");
        doAnswer(inv -> {
            ((Inquiry) inv.getArgument(0)).setId(123L);
            return 1;
        }).when(inquiryMapper).insert(any(Inquiry.class));

        service.create(1L, request(List.of(cargo("货A"), cargo("货B"))));

        ArgumentCaptor<InquiryCargo> captor = ArgumentCaptor.forClass(InquiryCargo.class);
        verify(cargoMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(InquiryCargo::getInquiryId)
            .containsExactly(123L, 123L);
        assertThat(captor.getAllValues()).extracting(InquiryCargo::getCargoNameCn)
            .containsExactly("货A", "货B");
    }

    @Test
    @DisplayName("create: 匿名询价 customerId=null 但有联系人时也允许")
    void create_anonymousWithContact_ok() {
        when(numberGenerator.generate("INQ")).thenReturn("INQ-20261201-000003");
        InquiryDtos.CreateRequest req = new InquiryDtos.CreateRequest(
            "SEA", null, "张三", "13800000000", "PORTAL",
            "SHA", "LAX", "EXPORT", "FOB", "FCL",
            LocalDate.now().plusDays(7), null, LocalDate.now().plusDays(3), 20,
            BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 1, "40HC",
            false, false, false, false, false, false, null, false, null, List.of());

        InquiryDtos.View view = service.create(1L, req);

        assertThat(view.customerId()).isNull();
        assertThat(view.contactName()).isEqualTo("张三");
    }

    @Test
    @DisplayName("create: cargoReadyDate 在过去 ⇒ 400")
    void create_cargoReadyInPast_rejected() {
        InquiryDtos.CreateRequest req = new InquiryDtos.CreateRequest(
            "SEA", 9L, "张三", "13800000000", "PORTAL",
            "SHA", "LAX", "EXPORT", "FOB", "FCL",
            LocalDate.now().plusDays(7), null, LocalDate.now().minusDays(1), 20,
            BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 1, "40HC",
            false, false, false, false, false, false, null, false, null, List.of());

        assertThatThrownBy(() -> service.create(1L, req))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.PARAM_INVALID);
    }

    private static InquiryDtos.CreateRequest request(List<InquiryDtos.CargoRequest> cargo) {
        return new InquiryDtos.CreateRequest(
            "SEA", 9L, "张三", "13800000000", "PORTAL",
            "SHA", "LAX", "EXPORT", "FOB", "FCL",
            LocalDate.now().plusDays(7), null, LocalDate.now().plusDays(3), 20,
            BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, 1, "40HC",
            false, false, false, false, false, false, null, false, null, cargo);
    }

    private static InquiryDtos.CargoRequest cargo(String name) {
        return new InquiryDtos.CargoRequest(name, "cargo", null, "CARTON",
            BigDecimal.ONE, "PCS", BigDecimal.TEN, BigDecimal.ONE,
            null, null, null, false, BigDecimal.valueOf(100), "USD", null);
    }
}
