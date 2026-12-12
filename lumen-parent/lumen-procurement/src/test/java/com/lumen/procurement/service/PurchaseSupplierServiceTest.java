package com.lumen.procurement.service;

import com.lumen.numbering.service.NumberGenerator;
import com.lumen.procurement.ProcurementErrorCode;
import com.lumen.procurement.ProcurementException;
import com.lumen.procurement.dto.ProcurementDtos;
import com.lumen.procurement.entity.PurchaseSupplier;
import com.lumen.procurement.mapper.PurchaseSupplierMapper;
import com.lumen.procurement.service.impl.PurchaseSupplierServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 供应商主数据单测. */
@ExtendWith(MockitoExtension.class)
class PurchaseSupplierServiceTest {

    @Mock private PurchaseSupplierMapper mapper;
    @Mock private NumberGenerator numberGenerator;

    private PurchaseSupplierService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseSupplierServiceImpl(mapper, numberGenerator);
    }

    @Test
    @DisplayName("创建供应商：SUP 编号 + ACTIVE")
    void create() {
        when(numberGenerator.generate("SUP")).thenReturn("SUP-001");
        when(mapper.insert(any(PurchaseSupplier.class))).thenReturn(1);

        ProcurementDtos.SupplierView view = service.create(1L,
                new ProcurementDtos.CreateSupplierRequest(null, "包装材料商", "张三",
                        "13800000000", "a@b.com", "PACKAGING", "NET30", "ok"));

        assertThat(view.supplierNo()).isEqualTo("SUP-001");
        assertThat(view.status()).isEqualTo("ACTIVE");
        assertThat(view.category()).isEqualTo("PACKAGING");
        verify(mapper, times(1)).insert(any(PurchaseSupplier.class));
    }

    @Test
    @DisplayName("重复供应商编码被拒")
    void duplicateCodeRejected() {
        when(mapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(1L,
                new ProcurementDtos.CreateSupplierRequest("SUP-001", "包装材料商", null,
                        null, null, "MATERIAL", null, null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.DUPLICATE_SUPPLIER.getCode());
    }

    @Test
    @DisplayName("非法品类被拒")
    void invalidCategoryRejected() {
        assertThatThrownBy(() -> service.create(1L,
                new ProcurementDtos.CreateSupplierRequest("SUP-001", "包装材料商", null,
                        null, null, "FOOD", null, null)))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    @DisplayName("停用供应商：状态 CAS")
    void suspend() {
        when(mapper.selectOne(any())).thenReturn(supplier("ACTIVE"));
        when(mapper.update(any(PurchaseSupplier.class), any())).thenReturn(1);

        ProcurementDtos.SupplierView view = service.changeStatus(1L, 9L, "SUSPENDED");

        assertThat(view.status()).isEqualTo("SUSPENDED");
        verify(mapper, times(1)).update(any(PurchaseSupplier.class), any());
    }

    @Test
    @DisplayName("非法状态被拒")
    void invalidStatusRejected() {
        assertThatThrownBy(() -> service.changeStatus(1L, 9L, "DELETED"))
                .isInstanceOf(ProcurementException.class)
                .extracting(e -> ((ProcurementException) e).getErrorCode().getCode())
                .isEqualTo(ProcurementErrorCode.PARAM_INVALID.getCode());
    }

    private PurchaseSupplier supplier(String status) {
        PurchaseSupplier s = new PurchaseSupplier();
        s.setId(9L);
        s.setTenantId(1L);
        s.setSupplierNo("SUP-001");
        s.setName("包装材料商");
        s.setCategory("PACKAGING");
        s.setSupplierStatus(status);
        return s;
    }
}
