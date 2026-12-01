package com.lumen.quotation;

import com.lumen.common.error.BizException;

/** 询价报价域业务异常. */
public class QuotationException extends BizException {
    public QuotationException(QuotationErrorCode code) {
        super(code);
    }

    public QuotationException(QuotationErrorCode code, String message) {
        super(code, message);
    }
}
