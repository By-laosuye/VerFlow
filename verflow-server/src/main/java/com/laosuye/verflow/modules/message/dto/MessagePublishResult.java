package com.laosuye.verflow.modules.message.dto;

import java.util.List;

/**
 * 消息投递结果。业务层可以据此记录日志，但任何情况下都不应据此改变业务状态。
 *
 * @param published 是否真正写入了一条新消息
 * @param duplicate 是否因幂等键重复被拦截
 * @param messageId 消息主体主键，重复投递时返回已存在消息的主键
 * @param receiverCount 本次落库的接收人数量
 * @param channels 各渠道投递结果
 * @param errorMessage 分发过程中的异常摘要，正常时为空
 * @author laosuye
 */
public record MessagePublishResult(boolean published, boolean duplicate, Long messageId, int receiverCount,
        List<ChannelSendResult> channels, String errorMessage) {

    /** 分发失败：任何异常都收敛为本结果，不向业务层抛出。 */
    public static MessagePublishResult failed(String errorMessage) {
        return new MessagePublishResult(false, false, null, 0, List.of(), errorMessage);
    }
}
