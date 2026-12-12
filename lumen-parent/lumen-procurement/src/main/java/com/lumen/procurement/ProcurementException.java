package com.lumen.procurement;

import com.lumen.common.error.BizException;

/** 采购供应域业务异常. */
public class ProcurementException extends BizException {
    public ProcurementException(ProcurementErrorCode code) {
        super(code);
    }

    public ProcurementException(ProcurementErrorCode code, String message) {
        super(code, message);
    }
}
