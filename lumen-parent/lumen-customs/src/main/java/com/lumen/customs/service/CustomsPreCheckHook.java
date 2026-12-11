package com.lumen.customs.service;

import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;

import java.util.List;

/** EP-6 提交前终检扩展点. */
public interface CustomsPreCheckHook {
    /** 校验通过返回明细校验结论；失败抛 CustomsException. */
    List<String> validate(CustomsDeclaration declaration, List<CustomsDeclarationItem> items);
}
