package com.lumen.segment;

import com.lumen.common.error.BizException;

/** 多式联运段域业务异常. */
public class SegmentException extends BizException {
    public SegmentException(SegmentErrorCode code) {
        super(code);
    }

    public SegmentException(SegmentErrorCode code, String message) {
        super(code, message);
    }
}
