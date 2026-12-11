package com.lumen.customs.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.customs.entity.CountryRegion;
import com.lumen.customs.entity.CustomerAddress;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.mapper.CountryRegionMapper;
import com.lumen.customs.mapper.CustomerAddressMapper;
import com.lumen.customs.mapper.HsCodeMapper;
import com.lumen.customs.service.impl.CountryRegionServiceImpl;
import com.lumen.customs.service.impl.CustomerAddressServiceImpl;
import com.lumen.customs.service.impl.HsCodeServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomsMasterDataServiceTest {

    @Mock private HsCodeMapper hsMapper;
    @Mock private CountryRegionMapper countryMapper;
    @Mock private CustomerAddressMapper addressMapper;

    private HsCodeService hsService;
    private CountryRegionService countryService;
    private CustomerAddressService addressService;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{HsCode.class, CountryRegion.class, CustomerAddress.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        hsService = new HsCodeServiceImpl(hsMapper);
        countryService = new CountryRegionServiceImpl(countryMapper);
        addressService = new CustomerAddressServiceImpl(addressMapper);
    }

    @Test
    @DisplayName("HS 取生效日期最新且版本最高的记录")
    void hsPicksNewestActiveVersion() {
        HsCode old = hs("2025-01-01", "2025");
        HsCode newer = hs("2026-01-01", "2026");
        when(hsMapper.selectList(any())).thenReturn(List.of(old, newer));

        HsCode result = hsService.findActive(1L, "0101");

        assertThat(result.getHsVersion()).isEqualTo("2026");
        assertThat(result.getRegulationDoc()).isEqualTo("QUARANTINE");
    }

    @Test
    @DisplayName("HS 无有效记录返回 null")
    void hsNotFound() {
        when(hsMapper.selectList(any())).thenReturn(List.of());
        assertThat(hsService.findActive(1L, "9999")).isNull();
    }

    @Test
    @DisplayName("按国家码查询地区")
    void countryByCode() {
        CountryRegion row = new CountryRegion();
        row.setId(1L);
        row.setCountryCode("CN");
        row.setCountryNameCn("中国");
        when(countryMapper.selectOne(any())).thenReturn(row);

        assertThat(countryService.getByCode(1L, "cn").getCountryNameCn()).isEqualTo("中国");
    }

    @Test
    @DisplayName("客户地址优先默认地址")
    void defaultAddressWins() {
        CustomerAddress normal = new CustomerAddress();
        normal.setId(1L);
        normal.setIsDefault(false);
        CustomerAddress def = new CustomerAddress();
        def.setId(2L);
        def.setIsDefault(true);
        when(addressMapper.selectList(any())).thenReturn(List.of(normal, def));

        assertThat(addressService.defaultAddress(1L, 7L).getId()).isEqualTo(2L);
    }

    private static HsCode hs(String date, String version) {
        HsCode row = new HsCode();
        row.setId(1L);
        row.setHsCode("0101");
        row.setHsVersion(version);
        row.setEffectiveFrom(LocalDate.parse(date));
        row.setRegulationDoc("QUARANTINE");
        return row;
    }
}
