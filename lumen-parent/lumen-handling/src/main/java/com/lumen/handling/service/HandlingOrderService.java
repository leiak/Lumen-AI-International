package com.lumen.handling.service;

import com.lumen.handling.dto.HandlingDtos;

import java.util.List;

/** 装卸作业服务. */
public interface HandlingOrderService {
    /** 创建装卸作业单（派工前）. */
    HandlingDtos.OrderView create(Long tenantId, HandlingDtos.CreateOrderRequest req);

    /** 派工 SCHEDULED→LOADING（hd.started）. */
    HandlingDtos.OrderView start(Long tenantId, Long orderId);

    /** 作业完成 LOADING→COMPLETED（hd.completed）. */
    HandlingDtos.OrderView complete(Long tenantId, Long orderId);

    /** 上报异常 LOADING→EXCEPTION（hd.exc）. */
    HandlingDtos.OrderView exception(Long tenantId, Long orderId, String reason);

    List<HandlingDtos.OrderView> listByTask(Long tenantId, Long taskId);

    /** 管理端列表：状态 / 转运任务可空，id 倒序. */
    List<HandlingDtos.OrderView> list(Long tenantId, String status, Long taskId);
}
