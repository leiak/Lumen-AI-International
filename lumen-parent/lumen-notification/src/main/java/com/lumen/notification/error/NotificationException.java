package com.lumen.notification.error;

import com.lumen.common.error.BizException;

/** 通知域业务异常 (4.57). */
public class NotificationException extends BizException {

    public NotificationException(NotificationErrorCode code) {
        super(code);
    }

    public NotificationException(NotificationErrorCode code, String message) {
        super(code, message);
    }
}
