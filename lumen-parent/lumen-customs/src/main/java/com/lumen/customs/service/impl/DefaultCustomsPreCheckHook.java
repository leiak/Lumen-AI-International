package com.lumen.customs.service.impl;

import com.lumen.customs.CustomsErrorCode;
import com.lumen.customs.CustomsException;
import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.service.CustomsPreCheckHook;
import com.lumen.customs.service.HsCodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 默认 EP-6：HS 有效、监管证件、合规主体、危险品许可. */
@Component
@RequiredArgsConstructor
public class DefaultCustomsPreCheckHook implements CustomsPreCheckHook {

    private final HsCodeService hsCodeService;

    @Override
    public List<String> validate(CustomsDeclaration declaration, List<CustomsDeclarationItem> items) {
        if (items == null || items.isEmpty()) {
            throw new CustomsException(CustomsErrorCode.PARAM_INVALID, "报关明细不能为空");
        }
        if (declaration.getDeclCompanyId() == null) {
            throw new CustomsException(CustomsErrorCode.COMPLIANCE_FAILED, "申报单位/AEO 主体不能为空");
        }

        List<String> results = new ArrayList<>();
        for (CustomsDeclarationItem item : items) {
            HsCode hs = hsCodeService.findActive(declaration.getTenantId(), item.getHsCode());
            if (hs == null) {
                throw new CustomsException(CustomsErrorCode.HS_NOT_FOUND,
                        "HS 编码未找到有效版本: " + item.getHsCode());
            }
            boolean needDoc = hs.getRegulationDoc() != null && !hs.getRegulationDoc().isBlank();
            if (needDoc && (item.getDocNo() == null || item.getDocNo().isBlank())) {
                throw new CustomsException(CustomsErrorCode.REGULATION_DOC_REQUIRED,
                        "HS " + item.getHsCode() + " 需要监管证件 " + hs.getRegulationDoc());
            }
            if (Boolean.TRUE.equals(hs.getIsDangerous())
                    && (item.getDocNo() == null || item.getDocNo().isBlank())) {
                throw new CustomsException(CustomsErrorCode.DANGEROUS_REQUIRES_PERMIT,
                        "危险品 HS " + item.getHsCode() + " 缺少监管许可");
            }
            item.setRegulationDoc(hs.getRegulationDoc());
            item.setRegulationDocRequired(needDoc);
            item.setRegulationCheckResult("PASS");
            results.add(item.getHsCode() + "->PASS");
        }
        return results;
    }
}
