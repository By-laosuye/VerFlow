package com.laosuye.verflow.modules.message.channel;

import com.laosuye.verflow.modules.message.dto.MessageContext;
import jakarta.annotation.PostConstruct;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 渠道注册表。启动时自动收集容器内全部 {@link NotifyChannel} 实现并按编码建索引，
 * 新增邮件或钉钉渠道只需新增实现类，分发器代码不需要改动。
 *
 * @author laosuye
 */
@Component
public class NotifyChannelRegistry {

    /** Spring 自动注入的全部渠道实现。 */
    @Autowired
    private List<NotifyChannel> notifyChannels;

    /** 渠道编码到实现的索引，保持 Bean 顺序，便于日志稳定输出。 */
    private final Map<String, NotifyChannel> channelIndex = new LinkedHashMap<>();

    /** 启动时登记渠道；编码重复直接失败，避免运行时静默覆盖。 */
    @PostConstruct
    void initialize() {
        for (NotifyChannel channel : notifyChannels) {
            NotifyChannel previous = channelIndex.putIfAbsent(channel.code(), channel);
            if (previous != null) {
                throw new IllegalStateException("通知渠道编码重复：" + channel.code());
            }
        }
    }

    /**
     * 返回当前接收该消息的全部渠道。
     *
     * @param context 消息上下文
     * @return 支持该消息的渠道列表，可能为空
     */
    public List<NotifyChannel> supporting(MessageContext context) {
        return channelIndex.values().stream().filter(channel -> channel.supports(context)).toList();
    }

    /**
     * 按编码取渠道，供后续渠道配置页与测试接口使用。
     *
     * @param code 渠道编码
     * @return 渠道实现，未注册时返回 null
     */
    public NotifyChannel get(String code) {
        return channelIndex.get(code);
    }
}
