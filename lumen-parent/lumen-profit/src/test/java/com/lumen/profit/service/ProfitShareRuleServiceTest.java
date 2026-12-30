package com.lumen.profit.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.ProfitShareRule;
import com.lumen.profit.mapper.ProfitShareRuleMapper;
import com.lumen.profit.service.impl.ProfitShareRuleServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 4.56 分润规则服务单测（Mockito）：创建校验/去重、停用状态、分页. */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProfitShareRuleService 分润规则单测")
class ProfitShareRuleServiceTest {

    @Mock private ProfitShareRuleMapper ruleMapper;

    @InjectMocks private ProfitShareRuleServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContext.set(1L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static ProfitDtos.CreateShareRuleRequest req() {
        ProfitDtos.CreateShareRuleRequest r = new ProfitDtos.CreateShareRuleRequest();
        r.setRuleName(" 海运承运商分成 ");
        r.setPartnerType("CARRIER");
        r.setPartnerId(501L);
        r.setShareRate(new BigDecimal("0.15"));
        return r;
    }

    private static ProfitShareRule rule(String status) {
        ProfitShareRule r = new ProfitShareRule();
        r.setId(71L);
        r.setTenantId(1L);
        r.setRuleName("海运承运商分成");
        r.setPartnerType("CARRIER");
        r.setPartnerId(501L);
        r.setShareRate(new BigDecimal("0.150000"));
        r.setStatus(status);
        return r;
    }

    private static void assertProfitError(Runnable action, ProfitErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ProfitException.class)
                .satisfies(e -> assertThat(((ProfitException) e).getErrorCode()).isEqualTo(expected));
    }

    @Test
    @DisplayName("创建成功：ACTIVE、名称去空白、比例 6 位、租户来自上下文")
    void createActiveRule() {
        when(ruleMapper.selectCount(any())).thenReturn(0L);
        when(ruleMapper.insert(any(ProfitShareRule.class))).thenAnswer(inv -> {
            ProfitShareRule r = inv.getArgument(0);
            r.setId(71L);
            return 1;
        });
        ProfitDtos.CreateShareRuleRequest q = req();
        q.setShareRate(new BigDecimal("0.1234567"));

        ProfitDtos.ShareRuleVO vo = service.create(q);

        assertThat(vo.getId()).isEqualTo(71L);
        assertThat(vo.getRuleName()).isEqualTo("海运承运商分成");
        assertThat(vo.getPartnerType()).isEqualTo("CARRIER");
        assertThat(vo.getPartnerId()).isEqualTo(501L);
        assertThat(vo.getShareRate()).isEqualByComparingTo("0.123457");
        assertThat(vo.getStatus()).isEqualTo("ACTIVE");

        ArgumentCaptor<ProfitShareRule> saved = ArgumentCaptor.forClass(ProfitShareRule.class);
        verify(ruleMapper).insert(saved.capture());
        assertThat(saved.getValue().getTenantId()).isEqualTo(1L);
        assertThat(saved.getValue().getShareRate()).isEqualByComparingTo("0.123457");
    }

    @Test
    @DisplayName("同一合作方已有 ACTIVE 规则 → RULE_DUPLICATED，不落库")
    void createDuplicatePartner() {
        when(ruleMapper.selectCount(any())).thenReturn(1L);
        assertProfitError(() -> service.create(req()), ProfitErrorCode.RULE_DUPLICATED);
        verify(ruleMapper, never()).insert(any(ProfitShareRule.class));
    }

    @Test
    @DisplayName("参数非法（空请求/名称/合作方类型/partnerId/比例越界）→ PARAM_INVALID，不落库")
    void createRejectsInvalid() {
        assertProfitError(() -> service.create(null), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest badName = req();
        badName.setRuleName("  ");
        assertProfitError(() -> service.create(badName), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest badType = req();
        badType.setPartnerType("SHIPPER");
        assertProfitError(() -> service.create(badType), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest badPartner = req();
        badPartner.setPartnerId(0L);
        assertProfitError(() -> service.create(badPartner), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest zeroRate = req();
        zeroRate.setShareRate(BigDecimal.ZERO);
        assertProfitError(() -> service.create(zeroRate), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest overRate = req();
        overRate.setShareRate(new BigDecimal("1.000001"));
        assertProfitError(() -> service.create(overRate), ProfitErrorCode.PARAM_INVALID);

        ProfitDtos.CreateShareRuleRequest nullRate = req();
        nullRate.setShareRate(null);
        assertProfitError(() -> service.create(nullRate), ProfitErrorCode.PARAM_INVALID);

        verifyNoInteractions(ruleMapper);
    }

    @Test
    @DisplayName("停用：ACTIVE → DISABLED 并 updateById")
    void disableActiveRule() {
        when(ruleMapper.selectById(71L)).thenReturn(rule("ACTIVE"));

        ProfitDtos.ShareRuleVO vo = service.disable(71L);

        assertThat(vo.getStatus()).isEqualTo("DISABLED");
        verify(ruleMapper).updateById(any(ProfitShareRule.class));
    }

    @Test
    @DisplayName("重复停用 → RULE_STATE_INVALID；不存在 → RULE_NOT_FOUND")
    void disableStateAndNotFound() {
        when(ruleMapper.selectById(71L)).thenReturn(rule("DISABLED"));
        assertProfitError(() -> service.disable(71L), ProfitErrorCode.RULE_STATE_INVALID);
        verify(ruleMapper, never()).updateById(any(ProfitShareRule.class));

        when(ruleMapper.selectById(999L)).thenReturn(null);
        assertProfitError(() -> service.disable(999L), ProfitErrorCode.RULE_NOT_FOUND);
        assertProfitError(() -> service.disable(null), ProfitErrorCode.RULE_NOT_FOUND);
    }

    @Test
    @DisplayName("分页：映射 VO 并透传总数")
    void pageMapsRecords() {
        Page<ProfitShareRule> page = new Page<>(1, 20);
        page.setRecords(List.of(rule("ACTIVE")));
        page.setTotal(1);
        when(ruleMapper.selectPage(any(Page.class), any())).thenReturn(page);

        PageResult<ProfitDtos.ShareRuleVO> res = service.page(1, 20, "ACTIVE", "CARRIER", "海运");

        assertThat(res.getTotal()).isEqualTo(1);
        assertThat(res.getRecords()).hasSize(1);
        ProfitDtos.ShareRuleVO vo = res.getRecords().get(0);
        assertThat(vo.getRuleName()).isEqualTo("海运承运商分成");
        assertThat(vo.getShareRate()).isEqualByComparingTo("0.15");
        assertThat(vo.getStatus()).isEqualTo("ACTIVE");
    }
}
