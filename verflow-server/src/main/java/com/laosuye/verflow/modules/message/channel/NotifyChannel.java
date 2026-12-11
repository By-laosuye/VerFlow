package com.laosuye.verflow.modules.message.channel;

import com.laosuye.verflow.modules.message.dto.ChannelSendResult;
import com.laosuye.verflow.modules.message.dto.MessageContext;
import com.laosuye.verflow.modules.message.dto.MessageEnvelope;

/**
 * 通知渠道契约。首期只有站内渠道，邮件、钉钉等外部渠道后续按同一契约新增实现类即可。
 * <p>
 * 三条硬约束：
 * 1. 渠道不读业务表，只消费渲染好的 {@link MessageEnvelope}，保证可以独立测试；
 * 2. 渠道不决定发给谁，接收人由 {@code MessageReceiverResolver} 统一解析；
 * 3. 渠道之间互不影响，单个渠道失败只记录结果，不中断其他渠道。
 *
 * @author laosuye
 */
public interface NotifyChannel {

    /**
     * 渠道编码，全局唯一，用于注册与日志定位。
     *
     * @return 渠道编码，例如 IN_SITE
     */
    String code();

    /**
     * 判断本渠道是否接收该消息。返回 false 时不会调用 {@link #send(MessageEnvelope)}，
     * 也不会产生任何写入，因此「渠道关闭」天然等同于「消息不落库」。
     *
     * @param context 消息上下文
     * @return 是否支持
     */
    boolean supports(MessageContext context);

    /**
     * 投递消息。实现方不允许抛异常给调用方，异常场景应返回 FAILED 结果；
     * 分发器仍会额外兜底捕获，避免单渠道异常影响其他渠道。
     *
     * @param envelope 渲染完成的消息信封
     * @return 投递结果
     */
    ChannelSendResult send(MessageEnvelope envelope);
}
