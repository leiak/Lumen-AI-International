package com.lumen.forecast;

import com.lumen.common.error.BizException;

/** 需求预测域业务异常. */
public class ForecastException extends BizException {

    public ForecastException(ForecastErrorCode code) {
        super(code);
    }

    public ForecastException(ForecastErrorCode code, String message) {
        super(code, message);
    }
}
