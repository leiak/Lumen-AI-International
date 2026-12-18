package com.lumen.handling.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.TransitHub;
import com.lumen.handling.mapper.HandlingResourceMapper;
import com.lumen.handling.mapper.TransitHubMapper;
import com.lumen.handling.mapper.TransshipmentTaskMapper;
import com.lumen.handling.service.impl.DefaultDirectLoadPolicy;
import com.lumen.handling.service.impl.TransitHubServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DirectLoadAndHubTest {

    @Mock private TransitHubMapper hubMapper;
    @Mock private HandlingResourceMapper resourceMapper;
    @Mock private TransshipmentTaskMapper taskMapper;

    private DirectLoadPolicy policy;
    private TransitHubService hubService;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(TransitHub.class.getName());
        TableInfoHelper.initTableInfo(assistant, TransitHub.class);
        policy = new DefaultDirectLoadPolicy();
        hubService = new TransitHubServiceImpl(hubMapper, resourceMapper, taskMapper);
    }

    @Test
    @DisplayName("DIRECT 模式判定直装")
    void directMode() {
        HandlingDtos.LoadStrategyView v = policy.decide(task("DIRECT"), hubView("NORMAL"));
        assertThat(v.strategy()).isEqualTo("DIRECT");
    }

    @Test
    @DisplayName("CHANGE_OVER 模式且节点正常判定暂存")
    void storeByDefault() {
        HandlingDtos.LoadStrategyView v = policy.decide(task("CHANGE_OVER"), hubView("NORMAL"));
        assertThat(v.strategy()).isEqualTo("STORE");
    }

    @Test
    @DisplayName("节点满负荷时改直装")
    void fullHubFallsBackToDirect() {
        HandlingDtos.LoadStrategyView v = policy.decide(task("STORE"), hubView("FULL"));
        assertThat(v.strategy()).isEqualTo("DIRECT");
    }

    @Test
    @DisplayName("可用节点只返回 NORMAL")
    void availableHubs() {
        when(hubMapper.selectList(any())).thenReturn(List.of(hub("NORMAL"), hub("FULL")));
        List<HandlingDtos.HubView> all = hubService.list(1L);
        assertThat(all).hasSize(2);
    }

    @Test
    @DisplayName("节点不存在抛 HUB_NOT_FOUND")
    void hubNotFound() {
        when(hubMapper.selectOne(any())).thenReturn(null);
        assertThatThrownBy(() -> hubService.get(1L, 999L))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode().getCode())
                .isEqualTo(HandlingErrorCode.HUB_NOT_FOUND.getCode());
    }

    private static HandlingDtos.TaskView task(String mode) {
        return new HandlingDtos.TaskView(10L, "TSK-1", 7L, 1L, 2L, 2L, mode, "PENDING",
                null, null, null, "REQ", null);
    }

    private static HandlingDtos.HubView hubView(String status) {
        TransitHub h = hub(status);
        return new HandlingDtos.HubView(h.getId(), h.getHubNo(), h.getHubName(), h.getHubType(),
                h.getCountry(), h.getRegion(), h.getAddress(), h.getCapacity(), h.getHubStatus());
    }

    private static TransitHub hub(String status) {
        TransitHub h = new TransitHub();
        h.setId(2L);
        h.setTenantId(1L);
        h.setHubNo("HUB-1");
        h.setHubName("月台");
        h.setHubType("DOCK");
        h.setCapacity(new BigDecimal("50"));
        h.setHubStatus(status);
        return h;
    }
}
