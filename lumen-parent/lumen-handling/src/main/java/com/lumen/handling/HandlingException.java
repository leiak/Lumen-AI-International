package com.lumen.handling;

import com.lumen.common.error.BizException;

/** 装卸与换装转运域业务异常. */
public class HandlingException extends BizException {
    public HandlingException(HandlingErrorCode code) {
        super(code);
    }

    public HandlingException(HandlingErrorCode code, String message) {
        super(code, message);
    }
}
