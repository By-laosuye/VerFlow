package com.laosuye.verflow.modules.message.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.message.channel.NotifyChannel;
import com.laosuye.verflow.modules.message.channel.NotifyChannelRegistry;
import com.laosuye.verflow.modules.message.dto.ChannelSendResult;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.dto.MessageContext;
import com.laosuye.verflow.modules.message.dto.MessageEnvelope;
import com.laosuye.verflow.modules.message.dto.MessagePublishResult;
import com.laosuye.verflow.modules.message.dto.MessageReceiverTarget;
import com.laosuye.verflow.modules.message.entity.SysMessage;
import com.laosuye.verflow.modules.message.enums.MessageLevel;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.mapper.SysMessageMapper;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 消息分发器，是业务代码与消息中心之间唯一的调用入口。
 * <p>
 * 关键约定：
 * 1. 对外不抛异常，任何失败只记 WARN 并返回失败结果，绝不冒泡回业务，避免消息影响发布与打包结果；
 * 2. 幂等依赖 dedup_key 唯一索引，不用「先查后插」——并发下先查后插会漏；
 * 3. 重复投递不会直接返回，而是继续走渠道补写接收关系，保证「主体写成功、接收关系写失败」的场景能自愈；
 * 4. 不开启独立事务：消息主体与接收关系分两次写入，部分失败由幂等键与唯一索引在下次收敛时补齐。
 *
 * @author laosuye
 */
@Service
public class MessageDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(MessageDispatcher.class);

    /** 消息来源：任务终态自动产生。 */
    private static final String SOURCE_SYSTEM = "SYSTEM";

    @Resource
    private SysMessageMapper messageMapper;

    @Autowired
    private MessageReceiverResolver receiverResolver;

    @Autowired
    private MessageTemplateRenderer templateRenderer;

    @Autowired
    private NotifyChannelRegistry channelRegistry;

    /**
     * 在当前事务提交之后投递消息。业务终态若处于事务中，必须走本方法：
     * 写在事务里会出现「消息说失败了、业务却回滚成功」的假消息，比不发更糟。
     * 无事务上下文时直接投递。
     *
     * @param command 消息投递命令
     */
    public void publishAfterCommit(MessageCommand command) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish(command);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(command);
            }
        });
    }

    /**
     * 投递一条消息。
     *
     * @param command 消息投递命令
     * @return 投递结果；任何异常都收敛为失败结果，不向调用方抛出
     */
    public MessagePublishResult publish(MessageCommand command) {
        try {
            return doPublish(command);
        } catch (Exception exception) {
            LOGGER.warn("消息投递失败 type={} dedupKey={} reason={}", command.type(), command.dedupKey(),
                    exception.getMessage(), exception);
            return MessagePublishResult.failed(exception.getMessage());
        }
    }

    /** 实际投递流程：解析接收人 → 确认渠道 → 幂等落库 → 逐渠道发送。 */
    private MessagePublishResult doPublish(MessageCommand command) {
        MessageType type = command.type();
        MessageLevel level = type.getLevel();
        List<MessageReceiverTarget> receivers = receiverResolver.resolve(command.creatorUserId());
        List<NotifyChannel> channels = channelRegistry.supporting(
                new MessageContext(type, level, receivers.size()));
        if (channels.isEmpty()) {
            LOGGER.info("没有启用的通知渠道，跳过消息投递 type={} dedupKey={}", type, command.dedupKey());
            return new MessagePublishResult(false, false, null, 0, List.of(), null);
        }

        MessageTemplateRenderer.RenderedMessage rendered = templateRenderer.render(command);
        SysMessage message = buildMessage(command, rendered);
        boolean duplicate = false;
        try {
            messageMapper.insert(message);
        } catch (DuplicateKeyException exception) {
            // 幂等键冲突说明该事件已经投递过，取回既有消息继续补写接收关系，保证失败重试可以自愈
            duplicate = true;
            message = messageMapper.selectOne(Wrappers.<SysMessage>lambdaQuery()
                    .eq(SysMessage::getDedupKey, command.dedupKey()));
            if (message == null) {
                LOGGER.warn("幂等键冲突但未查到既有消息，跳过投递 dedupKey={}", command.dedupKey());
                return MessagePublishResult.failed("幂等键冲突但未查到既有消息");
            }
        }

        MessageEnvelope envelope = new MessageEnvelope(message.getId(), type, level, message.getTitle(),
                message.getContent(), message.getLinkPath(), message.getBusinessNo(), message.getCreateTime(),
                receivers);
        List<ChannelSendResult> results = new ArrayList<>();
        for (NotifyChannel channel : channels) {
            try {
                results.add(channel.send(envelope));
            } catch (Exception exception) {
                // 单个渠道失败不影响其他渠道，也不影响业务
                results.add(ChannelSendResult.failed(channel.code(), exception.getMessage()));
                LOGGER.warn("渠道投递异常 messageId={} channel={} reason={}", message.getId(), channel.code(),
                        exception.getMessage(), exception);
            }
        }
        int receiverCount = results.stream().anyMatch(ChannelSendResult::isSent) ? receivers.size() : 0;
        LOGGER.info("消息投递完成 type={} messageId={} duplicate={} receiverCount={} channels={}", type,
                message.getId(), duplicate, receiverCount, results);
        return new MessagePublishResult(!duplicate, duplicate, message.getId(), receiverCount, results, null);
    }

    /** 组装消息主体，字段全部来自命令与渲染结果，不做额外业务查询。 */
    private SysMessage buildMessage(MessageCommand command, MessageTemplateRenderer.RenderedMessage rendered) {
        SysMessage message = new SysMessage();
        message.setMessageType(command.type().name());
        message.setEventLevel(command.type().getLevel().name());
        message.setTitle(rendered.title());
        message.setContent(rendered.content());
        message.setBusinessType(command.businessType().name());
        message.setBusinessId(command.businessId());
        message.setBusinessNo(command.businessNo());
        message.setLinkPath(rendered.linkPath());
        message.setDedupKey(command.dedupKey());
        message.setSource(SOURCE_SYSTEM);
        return message;
    }
}
