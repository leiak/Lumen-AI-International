package com.lumen.booking;

import com.lumen.common.error.BizException;

/** 订舱操作域业务异常. */
public class BookingException extends BizException {
    public BookingException(BookingErrorCode code) {
        super(code);
    }

    public BookingException(BookingErrorCode code, String message) {
        super(code, message);
    }
}
