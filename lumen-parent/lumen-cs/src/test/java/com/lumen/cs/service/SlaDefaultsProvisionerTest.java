package com.lumen.cs.service;

import com.lumen.cs.entity.BusinessCalendar;
import com.lumen.cs.entity.SlaConfig;
import com.lumen.cs.mapper.BusinessCalendarMapper;
import com.lumen.cs.mapper.HolidayMapper;
import com.lumen.cs.mapper.SlaConfigMapper;
import com.lumen.cs.service.impl.SlaDefaultsProvisioner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SlaDefaultsProvisioner} 单元测试（Iteration 4.11）.
 *
 * <p>覆盖：模板复制 / 幂等跳过 / 「只缺日历」时只补日历。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SlaDefaultsProvisioner 默认配置补齐单元测试")
class SlaDefaultsProvisionerTest {

    @Mock
    private SlaConfigMapper configMapper;
    @Mock
    private BusinessCalendarMapper calendarMapper;
    @Mock
    private HolidayMapper holidayMapper;
    @Mock
    private PlatformTransactionManager txManager;

    private SlaDefaultsProvisioner provisioner;

    @BeforeEach
    void setUp() {
        lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        // selectList 默认返回空（避免不同用例各自 stub 遗漏）
        lenient().when(configMapper.selectList(any())).thenReturn(List.of());
        lenient().when(calendarMapper.selectList(any())).thenReturn(List.of());
        lenient().when(holidayMapper.selectList(any())).thenReturn(List.of());
        // ⚠ selectCount 默认 0（=「这个租户还没有自己的行」⇒ 会走复制分支）。
        //   三个 mapper 显式 stub，避免依赖 Mockito 的默认返回值 ——
        //   实测确认：未 stub 的 Long 返回值是 0L（**不是** null）；
        //   所以漏 stub 不会 NPE，但会把「这个租户已有配置/日历」判定成「没有」
        //   ⇒ 用例会「因为错误的原因而绿」。
        lenient().when(configMapper.selectCount(any())).thenReturn(0L);
        lenient().when(calendarMapper.selectCount(any())).thenReturn(0L);
        lenient().when(holidayMapper.selectCount(any())).thenReturn(0L);
        provisioner = new SlaDefaultsProvisioner(configMapper, calendarMapper, holidayMapper, txManager);
    }

    @Test
    @DisplayName("租户没有 SLA 配置 → 从 tenant 0 的模板复制一份 (tenantId = 目标租户)")
    void ensureDefaults_copiesConfigTemplates() {
        when(configMapper.selectCount(any())).thenReturn(0L);
        when(configMapper.selectList(any())).thenReturn(List.of(templateConfig()));

        provisioner.ensureDefaults(42L);

        ArgumentCaptor<SlaConfig> cap = ArgumentCaptor.forClass(SlaConfig.class);
        verify(configMapper).insert(cap.capture());
        SlaConfig copy = cap.getValue();
        assertThat(copy.getTenantId()).isEqualTo(42L);
        assertThat(copy.getSeverity()).isEqualTo("HIGH");
        assertThat(copy.getLevel()).isEqualTo("L1");
        assertThat(copy.getResponseMinutes()).isEqualTo(30);
        assertThat(copy.getResolveMinutes()).isEqualTo(240);
        assertThat(copy.getEscalateToLevel()).isEqualTo("L2");
    }

    @Test
    @DisplayName("幂等: 租户已有自己的 SLA 配置 → 一条都不复制")
    void ensureDefaults_skipsWhenTenantHasOwnConfig() {
        when(configMapper.selectCount(any())).thenReturn(1L);

        provisioner.ensureDefaults(42L);

        verify(configMapper, never()).insert(any(SlaConfig.class));
        verify(configMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("幂等 (连调两次): 第一轮复制、第二轮 count 非 0 → 总共只复制 1 条")
    void ensureDefaults_secondCallCopiesNothing() {
        when(configMapper.selectCount(any())).thenReturn(0L, 1L);
        when(configMapper.selectList(any())).thenReturn(List.of(templateConfig()));

        provisioner.ensureDefaults(42L);
        provisioner.ensureDefaults(42L);

        verify(configMapper, times(1)).insert(any(SlaConfig.class));
    }

    @Test
    @DisplayName("只缺日历: 配置复制、日历不复制 (租户自己的日历优先)")
    void ensureDefaults_copiesConfigButKeepsOwnCalendar() {
        when(configMapper.selectCount(any())).thenReturn(0L);
        when(calendarMapper.selectCount(any())).thenReturn(1L);
        when(configMapper.selectList(any())).thenReturn(List.of(templateConfig()));

        provisioner.ensureDefaults(42L);

        verify(configMapper).insert(any(SlaConfig.class));
        verify(calendarMapper, never()).insert(any(BusinessCalendar.class));
        verify(calendarMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("日历模板也被复制 (weekday / 时间段照搬)")
    void ensureDefaults_copiesCalendarTemplates() {
        when(calendarMapper.selectCount(any())).thenReturn(0L);
        when(calendarMapper.selectList(any())).thenReturn(List.of(templateCalendar()));

        provisioner.ensureDefaults(42L);

        ArgumentCaptor<BusinessCalendar> cap = ArgumentCaptor.forClass(BusinessCalendar.class);
        verify(calendarMapper).insert(cap.capture());
        BusinessCalendar copy = cap.getValue();
        assertThat(copy.getTenantId()).isEqualTo(42L);
        assertThat(copy.getWeekday()).isEqualTo(1);
        assertThat(copy.getStartTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(copy.getEndTime()).isEqualTo(LocalTime.of(18, 0));
    }

    @Test
    @DisplayName("tenant 0 自己 → 不做任何事 (不自我复制)")
    void ensureDefaults_skipsTemplateTenant() {
        provisioner.ensureDefaults(0L);
        verify(configMapper, never()).selectCount(any());
        verify(configMapper, never()).insert(any(SlaConfig.class));
    }

    private static SlaConfig templateConfig() {
        SlaConfig c = new SlaConfig();
        c.setId(1L);
        c.setTenantId(0L);
        c.setSeverity("HIGH");
        c.setLevel("L1");
        c.setResponseMinutes(30);
        c.setResolveMinutes(240);
        c.setEscalateToLevel("L2");
        return c;
    }

    private static BusinessCalendar templateCalendar() {
        BusinessCalendar c = new BusinessCalendar();
        c.setId(1L);
        c.setTenantId(0L);
        c.setWeekday(1);
        c.setStartTime(LocalTime.of(9, 0));
        c.setEndTime(LocalTime.of(18, 0));
        return c;
    }
}
