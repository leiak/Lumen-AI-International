package com.lumen.handling.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingOrder;
import com.lumen.handling.mapper.HandlingOrderMapper;
import com.lumen.handling.service.impl.HandlingOrderServiceImpl;
import com.lumen.numbering.service.NumberGenerator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HandlingOrderServiceTest {

    @Mock private HandlingOrderMapper mapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private HandlingOrderService service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace(HandlingOrder.class.getName());
        TableInfoHelper.initTableInfo(assistant, HandlingOrder.class);
        service = new HandlingOrderServiceImpl(mapper, numberGenerator, stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("list：按状态/转运任务过滤并按 id 倒序")
    void listFilters() {
        when(mapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<HandlingOrder>> cap =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        List<HandlingDtos.OrderView> views = service.list(1L, "LOADING", 12L);
        verify(mapper).selectList(cap.capture());

        LambdaQueryWrapper<HandlingOrder> wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "LOADING", 12L);
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
        assertThat(views).isEmpty();
    }
}
