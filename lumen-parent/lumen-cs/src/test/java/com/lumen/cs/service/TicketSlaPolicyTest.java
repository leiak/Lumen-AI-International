package com.lumen.cs.service;

import com.lumen.cs.entity.CrmTicket;
import com.lumen.cs.entity.TicketSlaConfig;
import com.lumen.cs.mapper.TicketSlaConfigMapper;
import com.lumen.cs.service.impl.TicketSlaPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

/** 4.66 — 工单 SLA deadline 计算（create 钩子）。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("TicketSlaPolicy 单元测试 (4.66)")
class TicketSlaPolicyTest {

    private static final long TENANT = 1L;

    @Mock private TicketSlaConfigMapper configMapper;

    private TicketSlaPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new TicketSlaPolicy(configMapper);
    }

    private CrmTicket ticket(String priority) {
        CrmTicket t = new CrmTicket();
        t.setTenantId(TENANT);
        t.setPriority(priority);
        return t;
    }

    private TicketSlaConfig config(int response, int resolve) {
        TicketSlaConfig c = new TicketSlaConfig();
        c.setTenantId(TENANT);
        c.setPriority("URGENT");
        c.setResponseMinutes(response);
        c.setResolveMinutes(resolve);
        return c;
    }

    @Test
    @DisplayName("有配置 → 按 DB 时钟+分钟 回填响应/解决 deadline，间隔正确")
    void apply_configExists_setsDeadlines() {
        when(configMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(config(60, 240));
        LocalDateTime dbNow = LocalDateTime.of(2027, 1, 2, 12, 0, 0);
        when(configMapper.selectDbNow()).thenReturn(dbNow);
        CrmTicket t = ticket("URGENT");

        policy.apply(TENANT, t);

        assertThat(t.getSlaResponseDeadline()).isEqualTo(dbNow.plusMinutes(60));
        assertThat(t.getSlaResolveDeadline()).isEqualTo(dbNow.plusMinutes(240));
        Duration gap = Duration.between(t.getSlaResponseDeadline(), t.getSlaResolveDeadline());
        assertThat(gap.toMinutes()).isEqualTo(180);
    }

    @Test
    @DisplayName("无配置 → deadline 保持 null（不计时，向后兼容）")
    void apply_noConfig_leavesNull() {
        when(configMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        CrmTicket t = ticket("LOW");

        policy.apply(TENANT, t);

        assertThat(t.getSlaResponseDeadline()).isNull();
        assertThat(t.getSlaResolveDeadline()).isNull();
    }

    @Test
    @DisplayName("priority/tenant 为空 → 安全返回不查询")
    void apply_nullPriority_safe() {
        policy.apply(TENANT, ticket(null));
        policy.apply(null, ticket("HIGH"));
        org.mockito.Mockito.verifyNoInteractions(configMapper);
    }
}
