package com.lumen.customs;

import com.lumen.common.error.BizException;

/** 报关与关务域业务异常. */
public class CustomsException extends BizException {
    public CustomsException(CustomsErrorCode code) {
        super(code);
    }

    public CustomsException(CustomsErrorCode code, String message) {
        super(code, message);
    }
}
