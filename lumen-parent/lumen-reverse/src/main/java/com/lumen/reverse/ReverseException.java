package com.lumen.reverse;

import com.lumen.common.error.BizException;

/** 逆向物流域业务异常. */
public class ReverseException extends BizException {
    public ReverseException(ReverseErrorCode code) {
        super(code);
    }

    public ReverseException(ReverseErrorCode code, String message) {
        super(code, message);
    }
}
