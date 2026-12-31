package com.lumen.notification.service;

import com.lumen.common.api.PageResult;
import com.lumen.notification.dto.NotificationDtos;

import java.util.List;
import java.util.Map;

/** 通知消息管道：触发 / 查询 / 手工重试 / 到期重试（4.57）. */
public interface NotificationMessageService {

    /**
     * 按模板+渠道触发通知（事件驱动入口）：逐接收方创建消息并立即尝试发送。
     *
     * @param tenantId    租户
     * @param templateCode 模板编码
     * @param eventKey    触发事件键（审计用，可空）
     * @param bizType     业务类型（ORDER/TRACKING/QUOTATION/BOOKING，可空）
     * @param bizId       业务主键（可空）
     * @param recipients  渠道接收目标
     * @param vars        模板变量
     * @param dedupBase   去重基准（通常为事件 eventId；为空则不去重）
     * @return 实际创建的消息条数（退订/去重/每日上限命中不计）
     */
    int trigger(Long tenantId, String templateCode, String eventKey, String bizType, Long bizId,
                List<NotificationRecipient> recipients, Map<String, Object> vars, String dedupBase);

    PageResult<NotificationDtos.MessageVO> page(long pageNum, long pageSize, String status, String channel,
                                                String templateCode, String keyword);

    NotificationDtos.MessageVO getDetail(Long id);

    NotificationDtos.MessageVO retry(Long id);

    /** 扫描到期重试行并重发（调度入口），返回处理条数. */
    int retryDue();
}
