package com.lumen.profit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lumen.common.api.PageResult;
import com.lumen.common.tenant.TenantContext;
import com.lumen.profit.ProfitConstants;
import com.lumen.profit.ProfitErrorCode;
import com.lumen.profit.ProfitException;
import com.lumen.profit.dto.ProfitDtos;
import com.lumen.profit.entity.ProfitShareRule;
import com.lumen.profit.mapper.ProfitShareRuleMapper;
import com.lumen.profit.service.ProfitCalculator;
import com.lumen.profit.service.ProfitShareRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 分润规则服务实现（4.56）. */
@Service
@RequiredArgsConstructor
public class ProfitShareRuleServiceImpl implements ProfitShareRuleService {

    private final ProfitShareRuleMapper ruleMapper;

    @Override
    public PageResult<ProfitDtos.ShareRuleVO> page(long pageNum, long pageSize, String status,
                                                   String partnerType, String keyword) {
        Page<ProfitShareRule> p = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<ProfitShareRule> qw = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            qw.like(ProfitShareRule::getRuleName, keyword);
        }
        if (status != null && !status.isBlank()) {
            qw.eq(ProfitShareRule::getStatus, status.trim());
        }
        if (partnerType != null && !partnerType.isBlank()) {
            qw.eq(ProfitShareRule::getPartnerType, partnerType.trim());
        }
        qw.orderByDesc(ProfitShareRule::getId);
        Page<ProfitShareRule> res = ruleMapper.selectPage(p, qw);
        List<ProfitDtos.ShareRuleVO> vos = res.getRecords().stream()
                .map(ProfitShareRuleServiceImpl::toVO)
                .toList();
        return PageResult.of(vos, res.getTotal(), pageNum, pageSize);
    }

    @Override
    @Transactional
    public ProfitDtos.ShareRuleVO create(ProfitDtos.CreateShareRuleRequest req) {
        if (req == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "请求体不能为空");
        }
        String ruleName = req.getRuleName() == null ? null : req.getRuleName().trim();
        if (ruleName == null || ruleName.isEmpty() || ruleName.length() > 64) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "规则名称不能为空且不超过 64 字");
        }
        String partnerType = req.getPartnerType() == null ? null : req.getPartnerType().trim();
        if (!ProfitConstants.PARTNER_CARRIER.equals(partnerType)
                && !ProfitConstants.PARTNER_SALES.equals(partnerType)) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "不支持的合作方类型: " + req.getPartnerType());
        }
        if (req.getPartnerId() == null || req.getPartnerId() <= 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "partnerId 必须为正整数");
        }
        if (req.getShareRate() == null) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分润比例不能为空");
        }
        BigDecimal rate = req.getShareRate().setScale(ProfitCalculator.RATIO_SCALE, RoundingMode.HALF_UP);
        if (rate.signum() <= 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new ProfitException(ProfitErrorCode.PARAM_INVALID, "分润比例必须满足 0 < rate <= 1");
        }
        Long dup = ruleMapper.selectCount(new LambdaQueryWrapper<ProfitShareRule>()
                .eq(ProfitShareRule::getPartnerType, partnerType)
                .eq(ProfitShareRule::getPartnerId, req.getPartnerId())
                .eq(ProfitShareRule::getStatus, ProfitConstants.RULE_ACTIVE));
        if (dup != null && dup > 0) {
            throw new ProfitException(ProfitErrorCode.RULE_DUPLICATED);
        }
        ProfitShareRule rule = new ProfitShareRule();
        rule.setTenantId(TenantContext.require());
        rule.setRuleName(ruleName);
        rule.setPartnerType(partnerType);
        rule.setPartnerId(req.getPartnerId());
        rule.setShareRate(rate);
        rule.setStatus(ProfitConstants.RULE_ACTIVE);
        rule.setRemark(req.getRemark());
        ruleMapper.insert(rule);
        return toVO(rule);
    }

    @Override
    @Transactional
    public ProfitDtos.ShareRuleVO disable(Long id) {
        ProfitShareRule rule = requireRule(id);
        if (!ProfitConstants.RULE_ACTIVE.equals(rule.getStatus())) {
            throw new ProfitException(ProfitErrorCode.RULE_STATE_INVALID,
                    "分润规则当前状态 " + rule.getStatus() + " 不允许停用");
        }
        rule.setStatus(ProfitConstants.RULE_DISABLED);
        ruleMapper.updateById(rule);
        return toVO(rule);
    }

    private ProfitShareRule requireRule(Long id) {
        if (id == null) {
            throw new ProfitException(ProfitErrorCode.RULE_NOT_FOUND);
        }
        ProfitShareRule rule = ruleMapper.selectById(id);
        if (rule == null) {
            throw new ProfitException(ProfitErrorCode.RULE_NOT_FOUND);
        }
        return rule;
    }

    private static ProfitDtos.ShareRuleVO toVO(ProfitShareRule rule) {
        ProfitDtos.ShareRuleVO vo = new ProfitDtos.ShareRuleVO();
        BeanUtils.copyProperties(rule, vo);
        return vo;
    }
}
