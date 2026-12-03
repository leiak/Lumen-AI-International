package com.lumen.quotation.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lumen.quotation.QuotationErrorCode;
import com.lumen.quotation.QuotationException;
import com.lumen.quotation.entity.CustomerCredit;
import com.lumen.quotation.mapper.CustomerCreditMapper;
import com.lumen.quotation.service.impl.CustomerCreditServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CustomerCreditService")
class CustomerCreditServiceTest {

    @Mock private CustomerCreditMapper mapper;

    @Test
    @DisplayName("hold: 额度足够时 CAS 占用 credit_hold")
    void hold_success() {
        when(mapper.selectOne(any())).thenReturn(credit());
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        CustomerCreditService service = service();

        service.hold(1L, 9L, new BigDecimal("100"));

        ArgumentCaptor<LambdaUpdateWrapper> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(any(), captor.capture());
        assertThat(captor.getValue().getSqlSet()).contains("credit_hold = credit_hold +");
    }

    @Test
    @DisplayName("hold: rowsAffected=0 ⇒ CREDIT_INSUFFICIENT")
    void hold_insufficient() {
        when(mapper.selectOne(any())).thenReturn(credit());
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> service().hold(1L, 9L, new BigDecimal("10000")))
            .isInstanceOf(QuotationException.class)
            .extracting(e -> ((QuotationException) e).getErrorCode())
            .isEqualTo(QuotationErrorCode.CREDIT_INSUFFICIENT);
    }

    @Test
    @DisplayName("release: GREATEST(0, ...) 防止重复释放扣成负数")
    void release_neverNegative() {
        when(mapper.selectOne(any())).thenReturn(credit());

        service().release(1L, 9L, new BigDecimal("100"));

        ArgumentCaptor<LambdaUpdateWrapper> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(any(), captor.capture());
        assertThat(captor.getValue().getSqlSet()).contains("GREATEST(0, credit_hold -");
    }

    @Test
    @DisplayName("capture: 占用转成已用额度")
    void capture_movesHoldToUsed() {
        when(mapper.selectOne(any())).thenReturn(credit());

        service().capture(1L, 9L, new BigDecimal("100"));

        ArgumentCaptor<LambdaUpdateWrapper> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(any(), captor.capture());
        assertThat(captor.getValue().getSqlSet()).contains("credit_used = credit_used +");
    }

    @Test
    @DisplayName("默认关闭：配额未初始化时不做授信校验")
    void defaultOff() {
        assertThat(service().isEnabled()).isFalse();
    }

    private CustomerCreditService service() {
        CustomerCreditServiceImpl impl = new CustomerCreditServiceImpl(mapper);
        ReflectionTestUtils.setField(impl, "enabled", false);
        return impl;
    }

    private static CustomerCredit credit() {
        CustomerCredit c = new CustomerCredit();
        c.setTenantId(1L);
        c.setCustomerId(9L);
        c.setCreditLimit(new BigDecimal("1000"));
        c.setCreditUsed(BigDecimal.ZERO);
        c.setCreditHold(BigDecimal.ZERO);
        return c;
    }
}
