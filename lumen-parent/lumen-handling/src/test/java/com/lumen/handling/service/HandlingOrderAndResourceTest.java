package com.lumen.handling.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingOrder;
import com.lumen.handling.entity.HandlingResource;
import com.lumen.handling.event.HandlingEvent;
import com.lumen.handling.mapper.HandlingOrderMapper;
import com.lumen.handling.mapper.HandlingResourceMapper;
import com.lumen.handling.mapper.TransitHubMapper;
import com.lumen.handling.service.impl.HandlingOrderServiceImpl;
import com.lumen.handling.service.impl.HandlingResourceServiceImpl;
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

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HandlingOrderAndResourceTest {

    @Mock private HandlingOrderMapper orderMapper;
    @Mock private HandlingResourceMapper resourceMapper;
    @Mock private TransitHubMapper hubMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private HandlingOrderService orderService;
    private HandlingResourceService resourceService;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{HandlingOrder.class, HandlingResource.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        orderService = new HandlingOrderServiceImpl(orderMapper, numberGenerator, stateMachineEngine, eventBus);
        resourceService = new HandlingResourceServiceImpl(resourceMapper, eventBus, hubMapper);
        when(numberGenerator.generate("HDL")).thenReturn("HDL-000001");
    }

    @Test
    @DisplayName("资源占用成功：CAS 空闲→占用并发 resource.occupied")
    void occupySuccess() {
        when(resourceMapper.selectOne(any())).thenReturn(resource("IDLE", null));
        when(resourceMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.ResourceView v = resourceService.occupy(1L,
                new HandlingDtos.OccupyRequest(5L, "TSK-1", "REQ-OCC-1"));

        assertThat(v.resStatus()).isEqualTo("OCCUPIED");
        assertThat(v.occupiedBy()).isEqualTo("TSK-1");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.RESOURCE_OCCUPIED);
    }

    @Test
    @DisplayName("资源冲突：已占用时拒绝")
    void occupyConflictRejected() {
        when(resourceMapper.selectOne(any())).thenReturn(resource("OCCUPIED", "TSK-OTHER"));
        when(resourceMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        assertThatThrownBy(() -> resourceService.occupy(1L,
                new HandlingDtos.OccupyRequest(5L, "TSK-2", "REQ-OCC-2")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode().getCode())
                .isEqualTo(HandlingErrorCode.RESOURCE_CONFLICT.getCode());
    }

    @Test
    @DisplayName("同占用方重复请求幂等，不重复 CAS 不发事件")
    void occupyIdempotent() {
        when(resourceMapper.selectOne(any())).thenReturn(resource("OCCUPIED", "TSK-1"));

        resourceService.occupy(1L, new HandlingDtos.OccupyRequest(5L, "TSK-1", "REQ-OCC-1"));

        verify(resourceMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("资源释放成功：CAS 占用→空闲并发 resource.released")
    void releaseSuccess() {
        when(resourceMapper.selectOne(any())).thenReturn(resource("OCCUPIED", "TSK-1"));
        when(resourceMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.ResourceView v = resourceService.release(1L, 5L, "REQ-REL-1");

        assertThat(v.resStatus()).isEqualTo("IDLE");
        assertThat(v.occupiedBy()).isNull();
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.RESOURCE_RELEASED);
    }

    @Test
    @DisplayName("装卸作业创建 + 派工 SCHEDULED→LOADING 发 hd.started")
    void startPublishesEvent() {
        when(orderMapper.insert(any(HandlingOrder.class))).thenReturn(1);
        HandlingDtos.OrderView created = orderService.create(1L,
                new HandlingDtos.CreateOrderRequest(10L, "BOTH", 5L, 99L, "remark"));
        assertThat(created.hdStatus()).isEqualTo("SCHEDULED");

        when(orderMapper.selectOne(any())).thenReturn(order("SCHEDULED"));
        when(orderMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.OrderView started = orderService.start(1L, 20L);
        assertThat(started.hdStatus()).isEqualTo("LOADING");
        verify(stateMachineEngine).assertTransition("HD", "SCHEDULED", "LOADING");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.HD_STARTED);
    }

    @Test
    @DisplayName("作业完成 LOADING→COMPLETED 发 hd.completed")
    void completePublishesEvent() {
        when(orderMapper.selectOne(any())).thenReturn(order("LOADING"));
        when(orderMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.OrderView v = orderService.complete(1L, 20L);
        assertThat(v.hdStatus()).isEqualTo("COMPLETED");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.HD_COMPLETED);
    }

    @Test
    @DisplayName("作业异常 LOADING→EXCEPTION 发 hd.exc")
    void exceptionPublishesEvent() {
        when(orderMapper.selectOne(any())).thenReturn(order("LOADING"));
        when(orderMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);

        HandlingDtos.OrderView v = orderService.exception(1L, 20L, "破损");
        assertThat(v.hdStatus()).isEqualTo("EXCEPTION");
        ArgumentCaptor<DomainEvent> cap = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus).publish(cap.capture());
        assertThat(cap.getValue().eventType()).isEqualTo(HandlingEvent.HD_EXC);
    }

    private static HandlingResource resource(String status, String occupiedBy) {
        HandlingResource r = new HandlingResource();
        r.setId(5L);
        r.setTenantId(1L);
        r.setResourceNo("RES-1");
        r.setResourceType("DOCK");
        r.setCapacity(new BigDecimal("10"));
        r.setResStatus(status);
        r.setOccupiedBy(occupiedBy);
        return r;
    }

    private static HandlingOrder order(String status) {
        HandlingOrder o = new HandlingOrder();
        o.setId(20L);
        o.setTenantId(1L);
        o.setHandlingNo("HDL-000001");
        o.setTransshipmentTaskId(10L);
        o.setWorkType("BOTH");
        o.setHdStatus(status);
        return o;
    }
}
