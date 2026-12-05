package com.lumen.booking.service.impl;

import com.lumen.booking.BookingErrorCode;
import com.lumen.booking.BookingException;
import com.lumen.booking.service.DocumentHook;
import org.springframework.stereotype.Component;

/** EP-4 默认实现：明确返回 501，不静默给出空文档. */
@Component
public class UnsupportedDocumentHook implements DocumentHook {
    @Override
    public byte[] render(DocumentRequest request) {
        throw new BookingException(BookingErrorCode.DOCUMENT_NOT_SUPPORTED,
                "单证生成暂不支持: " + request.documentType());
    }
}
