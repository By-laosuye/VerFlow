package com.laosuye.verflow.modules.message.dto;

import com.laosuye.verflow.modules.message.enums.MessageLevel;
import com.laosuye.verflow.modules.message.enums.MessageType;

/**
 * 渠道判定所需的上下文。渠道只能据此决定是否支持该消息，
 * 不能据此改变接收人范围，接收人由 {@code MessageReceiverResolver} 单独决定。
 *
 * @param type 事件类型
 * @param level 消息等级
 * @param receiverCount 本条消息的接收人数量
 * @author laosuye
 */
public record MessageContext(MessageType type, MessageLevel level, int receiverCount) {
}
