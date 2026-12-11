package com.laosuye.verflow.modules.message.dto;

import com.laosuye.verflow.modules.message.enums.MessageLevel;
import com.laosuye.verflow.modules.message.enums.MessageType;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 渠道投递信封，包含渲染完成的消息内容与接收人快照。
 * 渠道实现只消费本对象，不读业务表、不决定接收人，便于后续邮件与钉钉渠道独立演进。
 *
 * @param messageId 消息主体主键
 * @param type 事件类型
 * @param level 消息等级
 * @param title 消息标题
 * @param content 消息正文，已脱敏
 * @param linkPath 站内跳转路径
 * @param businessNo 业务编号快照
 * @param createTime 消息创建时间
 * @param receivers 接收人快照
 * @author laosuye
 */
public record MessageEnvelope(Long messageId, MessageType type, MessageLevel level, String title, String content,
        String linkPath, String businessNo, LocalDateTime createTime, List<MessageReceiverTarget> receivers) {
}
