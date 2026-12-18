package com.lumen.handling.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.extension.outbox.EventBus;
import com.lumen.handling.HandlingErrorCode;
import com.lumen.handling.HandlingException;
import com.lumen.handling.dto.HandlingDtos;
import com.lumen.handling.entity.HandlingResource;
import com.lumen.handling.entity.TransitHub;
import com.lumen.handling.entity.TransshipmentTask;
import com.lumen.handling.mapper.HandlingResourceMapper;
import com.lumen.handling.mapper.TransitHubMapper;
import com.lumen.handling.mapper.TransshipmentTaskMapper;
import com.lumen.handling.service.impl.HandlingResourceServiceImpl;
import com.lumen.handling.service.impl.TransitHubServiceImpl;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 4.42-T1 — 枢纽/资源 CRUD 服务层：创建、非空覆盖更新、删除前置检查、全量列表。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("4.42 枢纽/资源 CRUD 服务层")
class HandlingCrudServiceTest {

    @Mock private TransitHubMapper hubMapper;
    @Mock private HandlingResourceMapper resourceMapper;
    @Mock private TransshipmentTaskMapper taskMapper;
    @Mock private EventBus eventBus;

    private TransitHubService hubService;
    private HandlingResourceService resourceService;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{TransitHub.class, HandlingResource.class, TransshipmentTask.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        hubService = new TransitHubServiceImpl(hubMapper, resourceMapper, taskMapper);
        resourceService = new HandlingResourceServiceImpl(resourceMapper, eventBus, hubMapper);
        when(hubMapper.insert(any(TransitHub.class))).thenAnswer(inv -> {
            ((TransitHub) inv.getArgument(0)).setId(88L);
            return 1;
        });
        when(resourceMapper.insert(any(HandlingResource.class))).thenAnswer(inv -> {
            ((HandlingResource) inv.getArgument(0)).setId(99L);
            return 1;
        });
        when(hubMapper.updateById(any(TransitHub.class))).thenReturn(1);
        when(resourceMapper.updateById(any(HandlingResource.class))).thenReturn(1);
        when(hubMapper.deleteById(any(Long.class))).thenReturn(1);
        when(resourceMapper.deleteById(any(Long.class))).thenReturn(1);
    }

    // ------------------------------- 枢纽 -------------------------------

    @Test
    @DisplayName("createHub 成功：默认 YARD / NORMAL，编号与名称落库")
    void createHub() {
        when(hubMapper.selectCount(any())).thenReturn(0L);

        HandlingDtos.HubView v = hubService.create(1L,
                new HandlingDtos.HubUpsertRequest("HUB-NEW-01", "新枢纽", null, "CN", "华东", null,
                        new BigDecimal("120.0000"), null));

        assertThat(v.id()).isEqualTo(88L);
        assertThat(v.hubNo()).isEqualTo("HUB-NEW-01");
        assertThat(v.hubName()).isEqualTo("新枢纽");
        assertThat(v.hubType()).isEqualTo("YARD");
        assertThat(v.hubStatus()).isEqualTo("NORMAL");
        assertThat(v.country()).isEqualTo("CN");
        ArgumentCaptor<TransitHub> cap = ArgumentCaptor.forClass(TransitHub.class);
        verify(hubMapper).insert(cap.capture());
        assertThat(cap.getValue().getTenantId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("createHub 编号重复抛 DUPLICATE_NO")
    void createHubDuplicated() {
        when(hubMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> hubService.create(1L, hubReq("HUB-1", "名称")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.DUPLICATE_NO);
        verify(hubMapper, never()).insert(any(TransitHub.class));
    }

    @Test
    @DisplayName("createHub 缺编号或名称抛 PARAM_INVALID")
    void createHubInvalid() {
        assertThatThrownBy(() -> hubService.create(1L, hubReq("  ", "名称")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.PARAM_INVALID);
        assertThatThrownBy(() -> hubService.create(1L, hubReq("HUB-1", null)))
                .isInstanceOf(HandlingException.class);
    }

    @Test
    @DisplayName("updateHub 非空字段覆盖，编号不被改写")
    void updateHub() {
        TransitHub row = hub("HUB-OLD", "旧名称");
        when(hubMapper.selectOne(any())).thenReturn(row);

        HandlingDtos.HubView v = hubService.update(1L, 88L,
                new HandlingDtos.HubUpsertRequest("HUB-HACK", "新名称", "DOCK", null, null,
                        "新地址", null, "MAINTENANCE"));

        assertThat(v.hubNo()).isEqualTo("HUB-OLD");
        assertThat(v.hubName()).isEqualTo("新名称");
        assertThat(v.hubStatus()).isEqualTo("MAINTENANCE");
        ArgumentCaptor<TransitHub> cap = ArgumentCaptor.forClass(TransitHub.class);
        verify(hubMapper).updateById(cap.capture());
        assertThat(cap.getValue().getHubNo()).isEqualTo("HUB-OLD");
    }

    @Test
    @DisplayName("updateHub 不存在抛 HUB_NOT_FOUND")
    void updateHubNotFound() {
        when(hubMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> hubService.update(1L, 88L, hubReq("X", "Y")))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_NOT_FOUND);
    }

    @Test
    @DisplayName("deleteHub 无引用成功")
    void deleteHub() {
        when(hubMapper.selectOne(any())).thenReturn(hub("HUB-1", "枢纽"));
        when(resourceMapper.selectCount(any())).thenReturn(0L);
        when(taskMapper.selectCount(any())).thenReturn(0L);

        hubService.delete(1L, 88L);

        verify(hubMapper).deleteById(88L);
    }

    @Test
    @DisplayName("deleteHub 有资源引用抛 HUB_IN_USE")
    void deleteHubWithResources() {
        when(hubMapper.selectOne(any())).thenReturn(hub("HUB-1", "枢纽"));
        when(resourceMapper.selectCount(any())).thenReturn(2L);

        assertThatThrownBy(() -> hubService.delete(1L, 88L))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_IN_USE);
        verify(hubMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("deleteHub 有转运任务引用抛 HUB_IN_USE")
    void deleteHubWithTasks() {
        when(hubMapper.selectOne(any())).thenReturn(hub("HUB-1", "枢纽"));
        when(resourceMapper.selectCount(any())).thenReturn(0L);
        when(taskMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> hubService.delete(1L, 88L))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_IN_USE);
    }

    // ------------------------------- 资源 -------------------------------

    @Test
    @DisplayName("createResource 成功：校验枢纽后固定 IDLE")
    void createResource() {
        when(resourceMapper.selectCount(any())).thenReturn(0L);
        when(hubMapper.selectOne(any())).thenReturn(hub("HUB-1", "枢纽"));

        HandlingDtos.ResourceView v = resourceService.create(1L,
                new HandlingDtos.ResourceUpsertRequest("RES-NEW-1", "DOCK", new BigDecimal("50"), 88L, "备注"));

        assertThat(v.id()).isEqualTo(99L);
        assertThat(v.resStatus()).isEqualTo("IDLE");
        assertThat(v.occupiedBy()).isNull();
        assertThat(v.transitHubId()).isEqualTo(88L);
        ArgumentCaptor<HandlingResource> cap = ArgumentCaptor.forClass(HandlingResource.class);
        verify(resourceMapper).insert(cap.capture());
        assertThat(cap.getValue().getTenantId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("createResource 枢纽不存在抛 HUB_NOT_FOUND")
    void createResourceHubMissing() {
        when(resourceMapper.selectCount(any())).thenReturn(0L);
        when(hubMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> resourceService.create(1L, resReq("RES-1", "DOCK", 88L)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.HUB_NOT_FOUND);
    }

    @Test
    @DisplayName("createResource 编号重复 / 参数错误")
    void createResourceRejected() {
        when(resourceMapper.selectCount(any())).thenReturn(1L);
        assertThatThrownBy(() -> resourceService.create(1L, resReq("RES-1", "DOCK", null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.DUPLICATE_NO);

        assertThatThrownBy(() -> resourceService.create(1L, resReq(null, "DOCK", null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.PARAM_INVALID);
    }

    @Test
    @DisplayName("updateResource 非空字段覆盖，状态与占用方不被改写")
    void updateResource() {
        HandlingResource row = resource("IDLE", null);
        row.setOccupiedBy("OP-9");
        row.setResStatus("OCCUPIED");
        when(resourceMapper.selectOne(any())).thenReturn(row);
        when(hubMapper.selectOne(any())).thenReturn(hub("HUB-1", "枢纽"));

        HandlingDtos.ResourceView v = resourceService.update(1L, 99L,
                new HandlingDtos.ResourceUpsertRequest("HACK", "EQUIPMENT", new BigDecimal("8"), 88L, null));

        assertThat(v.resourceNo()).isEqualTo("RES-0005");
        assertThat(v.resStatus()).isEqualTo("OCCUPIED");
        assertThat(v.occupiedBy()).isEqualTo("OP-9");
        assertThat(v.resourceType()).isEqualTo("EQUIPMENT");
        verify(resourceMapper).updateById(any(HandlingResource.class));
    }

    @Test
    @DisplayName("updateResource 不存在抛 RESOURCE_NOT_FOUND")
    void updateResourceNotFound() {
        when(resourceMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> resourceService.update(1L, 99L, resReq("X", "DOCK", null)))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    @DisplayName("deleteResource 空闲成功，占用中抛 RESOURCE_IN_USE")
    void deleteResource() {
        when(resourceMapper.selectOne(any())).thenReturn(resource("IDLE", null));
        resourceService.delete(1L, 99L);
        verify(resourceMapper).deleteById(99L);

        when(resourceMapper.selectOne(any())).thenReturn(resource("OCCUPIED", "OP-9"));
        assertThatThrownBy(() -> resourceService.delete(1L, 99L))
                .isInstanceOf(HandlingException.class)
                .extracting(e -> ((HandlingException) e).getErrorCode())
                .isEqualTo(HandlingErrorCode.RESOURCE_IN_USE);
    }

    @Test
    @DisplayName("list 返回全量（含占用中），支持 hubId/status 筛选")
    void listAllResources() {
        when(resourceMapper.selectList(any())).thenReturn(List.of(resource("IDLE", null), resource("OCCUPIED", "OP-9")));

        List<HandlingDtos.ResourceView> all = resourceService.list(1L, null, null);
        assertThat(all).hasSize(2);
        assertThat(all.get(1).resStatus()).isEqualTo("OCCUPIED");

        List<HandlingDtos.ResourceView> filtered = resourceService.list(1L, 88L, "OCCUPIED");
        assertThat(filtered).hasSize(2);
        verify(resourceMapper, org.mockito.Mockito.times(2)).selectList(any());
    }

    // ------------------------------- helpers -------------------------------

    private static HandlingDtos.HubUpsertRequest hubReq(String no, String name) {
        return new HandlingDtos.HubUpsertRequest(no, name, null, null, null, null, null, null);
    }

    private static HandlingDtos.ResourceUpsertRequest resReq(String no, String type, Long hubId) {
        return new HandlingDtos.ResourceUpsertRequest(no, type, null, hubId, null);
    }

    private static TransitHub hub(String no, String name) {
        TransitHub h = new TransitHub();
        h.setId(88L);
        h.setTenantId(1L);
        h.setHubNo(no);
        h.setHubName(name);
        h.setHubType("YARD");
        h.setHubStatus("NORMAL");
        h.setVersion(0);
        return h;
    }

    private static HandlingResource resource(String status, String occupiedBy) {
        HandlingResource r = new HandlingResource();
        r.setId(99L);
        r.setTenantId(1L);
        r.setResourceNo("RES-0005");
        r.setResourceType("FORKLIFT");
        r.setCapacity(new BigDecimal("3"));
        r.setResStatus(status);
        r.setOccupiedBy(occupiedBy);
        r.setVersion(0);
        return r;
    }
}
