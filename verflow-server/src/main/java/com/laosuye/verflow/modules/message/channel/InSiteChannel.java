package com.laosuye.verflow.modules.message.channel;

import com.laosuye.verflow.modules.message.dto.ChannelSendResult;
import com.laosuye.verflow.modules.message.dto.MessageContext;
import com.laosuye.verflow.modules.message.dto.MessageEnvelope;
import com.laosuye.verflow.modules.message.dto.MessageReceiverTarget;
import com.laosuye.verflow.modules.message.entity.SysMessageReceiver;
import com.laosuye.verflow.modules.message.mapper.SysMessageReceiverMapper;
import com.laosuye.verflow.modules.message.service.MessageStreamService;
import jakarta.annotation.Resource;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 站内消息渠道。消息主体由分发器写入，本渠道负责把接收关系落到 sys_message_receiver，
 * 并在落库成功后通过 SSE 把消息实时推给在线用户。
 * 接收关系依赖唯一索引实现幂等，重复投递与失败重试都不会产生重复未读。
 *
 * @author laosuye
 */
@Component
public class InSiteChannel implements NotifyChannel {

    private static final Logger LOGGER = LoggerFactory.getLogger(InSiteChannel.class);

    /** 站内渠道编码。 */
    public static final String CODE = "IN_SITE";

    /** 站内渠道开关，关闭后消息不再落库，业务终态不受影响。 */
    @Value("${verflow.message.in-site-enabled:true}")
    private boolean enabled;

    @Resource
    private SysMessageReceiverMapper messageReceiverMapper;

    /** 实时推送服务，接收关系落库成功后把消息推给在线用户。 */
    @Autowired
    private MessageStreamService messageStreamService;

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public boolean supports(MessageContext context) {
        return enabled;
    }

    @Override
    public ChannelSendResult send(MessageEnvelope envelope) {
        List<MessageReceiverTarget> receivers = envelope.receivers();
        if (receivers == null || receivers.isEmpty()) {
            return ChannelSendResult.skipped(CODE, "没有可用接收人");
        }
        List<SysMessageReceiver> relations = receivers.stream()
                .map(receiver -> toRelation(envelope.messageId(), receiver))
                .toList();
        int inserted = messageReceiverMapper.insertBatchIgnoreDuplicate(relations);
        LOGGER.info("站内消息已投递 messageId={} type={} receiverCount={} inserted={}", envelope.messageId(),
                envelope.type(), relations.size(), inserted);
        // 推送放在落库之后：先把接收关系写进来，再通知在线页面，避免弹了提醒但列表里查不到
        pushQuietly(envelope);
        return ChannelSendResult.sent(CODE);
    }

    /** 推送失败不影响站内消息落库与业务终态，只记日志。 */
    private void pushQuietly(MessageEnvelope envelope) {
        try {
            messageStreamService.push(envelope);
        } catch (RuntimeException exception) {
            LOGGER.warn("站内消息实时推送失败 messageId={} reason={}", envelope.messageId(), exception.getMessage());
        }
    }

    /** 接收关系只写必要字段，审计字段由表默认值填充，避免批量插入时逐条计算。 */
    private SysMessageReceiver toRelation(Long messageId, MessageReceiverTarget receiver) {
        SysMessageReceiver relation = new SysMessageReceiver();
        relation.setMessageId(messageId);
        relation.setReceiverUserId(receiver.userId());
        relation.setReceiverName(receiver.displayName());
        relation.setReadFlag(0);
        return relation;
    }
}
