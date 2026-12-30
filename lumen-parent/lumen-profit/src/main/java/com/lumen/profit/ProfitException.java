package com.lumen.profit;

import com.lumen.common.error.BizException;

/** 分润与成本分摊域业务异常. */
public class ProfitException extends BizException {

    public ProfitException(ProfitErrorCode code) {
        super(code);
    }

    public ProfitException(ProfitErrorCode code, String message) {
        super(code, message);
    }
}
