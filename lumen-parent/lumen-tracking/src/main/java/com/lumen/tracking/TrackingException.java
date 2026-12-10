package com.lumen.tracking;

import com.lumen.common.error.BizException;

/** 跟踪与异常域业务异常. */
public class TrackingException extends BizException {
    public TrackingException(TrackingErrorCode code) {
        super(code);
    }

    public TrackingException(TrackingErrorCode code, String message) {
        super(code, message);
    }
}
