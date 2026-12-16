package com.laosuye.verflow.modules.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.message.dto.MessageEnvelope;
import com.laosuye.verflow.modules.message.dto.MessageListItem;
import com.laosuye.verflow.modules.message.dto.MessageReceiverTarget;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 站内消息实时推送服务。
 * <p>
 * 用 SSE 把新消息直接推给在线用户，替代前端 30 秒轮询。三个关键设计：
 * 1. 连接按用户主键维护，一条用户可以有多个页面同时在线，推送时逐个发送；
 * 2. 心跳由一个调度线程统一发送，不是每条连接各占一个线程；连接空闲时不占用容器线程；
 * 3. 推送不落库、不读业务表，只消费分发器已经渲染好的消息信封，失败只记日志，绝不影响消息投递。
 *
 * @author laosuye
 */
@Service
public class MessageStreamService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MessageStreamService.class);

    /** 心跳注释间隔，避免反向代理因长时间无数据断开连接。 */
    private static final long HEARTBEAT_INTERVAL_MILLIS = 15_000L;

    /** 推送摘要的最大长度，与列表接口保持一致，避免推送体比列表还大。 */
    private static final int MAX_SUMMARY_LENGTH = 120;

    /** JSON 序列化器，用于推送结构化消息。 */
    @Autowired
    private ObjectMapper objectMapper;

    /** 用户主键到该用户全部在线连接的映射。 */
    private final Map<Long, Set<StreamConnection>> connections = new ConcurrentHashMap<>();

    /** 心跳调度器：单线程统一给所有连接发注释行。 */
    private final ScheduledExecutorService heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "message-sse-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    /** 应用启动后开始周期性发送心跳。 */
    @PostConstruct
    public void startHeartbeat() {
        heartbeatScheduler.scheduleWithFixedDelay(this::heartbeat, HEARTBEAT_INTERVAL_MILLIS,
                HEARTBEAT_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
    }

    /** 应用停止时结束心跳线程并释放所有连接引用。 */
    @PreDestroy
    public void shutdown() {
        heartbeatScheduler.shutdownNow();
        connections.clear();
    }

    /**
     * 建立一条当前用户的消息事件流。
     * 连接建立后立即回一个 ready 事件，前端据此确认通道可用并停止轮询兜底。
     *
     * @param userId 当前登录用户主键
     * @return SSE 连接
     */
    public SseEmitter open(Long userId) {
        // 0 表示不设置容器级超时，连接由前端在心跳丢失或页面关闭时主动断开
        SseEmitter emitter = new SseEmitter(0L);
        StreamConnection connection = new StreamConnection(userId, emitter);
        // 客户端断开时容器触发这些回调：先标记关闭，心跳/推送据此跳过，避免继续向死连接写入
        emitter.onCompletion(() -> {
            connection.close();
            remove(connection);
        });
        emitter.onTimeout(() -> {
            connection.close();
            remove(connection);
            connection.complete();
        });
        emitter.onError(throwable -> {
            connection.close();
            remove(connection);
        });
        connections.computeIfAbsent(userId, key -> ConcurrentHashMap.newKeySet()).add(connection);
        // 首帧只表示通道就绪，不带业务数据；发送失败说明连接已不可用，直接清理
        if (!connection.send("ready", "{\"connected\":true}")) {
            remove(connection);
            connection.complete();
        }
        LOGGER.info("消息事件流已建立 userId={} 当前连接数={}", userId, connectionCount(userId));
        return emitter;
    }

    /**
     * 把一条新消息推送给全部在线接收人。
     * 用户不在线时直接跳过：消息已经落库，前端重连后会重新拉取未读数与列表补齐。
     *
     * @param envelope 已渲染完成的消息信封
     */
    public void push(MessageEnvelope envelope) {
        if (envelope == null || envelope.receivers() == null || envelope.receivers().isEmpty()) {
            return;
        }
        String payload;
        try {
            payload = objectMapper.writeValueAsString(toListItem(envelope));
        } catch (JsonProcessingException exception) {
            LOGGER.warn("消息推送序列化失败 messageId={} reason={}", envelope.messageId(), exception.getMessage());
            return;
        }
        for (MessageReceiverTarget receiver : envelope.receivers()) {
            Set<StreamConnection> userConnections = connections.get(receiver.userId());
            if (userConnections == null || userConnections.isEmpty()) {
                continue;
            }
            for (StreamConnection connection : userConnections) {
                // 发送失败说明该连接已断开，移除并结束，避免继续占用引用
                if (connection.isClosed() || !connection.send("message", payload)) {
                    remove(connection);
                    connection.close();
                    connection.complete();
                }
            }
        }
    }

    /** 给所有在线连接发送心跳注释，失败的直接清理。 */
    private void heartbeat() {
        try {
            connections.values().forEach(userConnections -> userConnections.forEach(connection -> {
                if (connection.isClosed() || !connection.comment("ping")) {
                    remove(connection);
                    connection.close();
                    connection.complete();
                }
            }));
        } catch (Exception exception) {
            // 心跳线程不能因为一次异常就停掉：SseEmitter.send 的实际写入发生在异步派发阶段，
            // 客户端断开时的 IOException 可能在任意位置抛出，统一在此吞掉，绝不让其冒泡到异常处理链。
            LOGGER.warn("消息事件流心跳发送异常 reason={}", exception.getMessage());
        }
    }

    /** 从连接表中移除指定连接，用户没有剩余连接时一并移除该用户的键。 */
    private void remove(StreamConnection connection) {
        Set<StreamConnection> userConnections = connections.get(connection.userId);
        if (userConnections == null) {
            return;
        }
        userConnections.remove(connection);
        if (userConnections.isEmpty()) {
            // 用 remove(key, value) 形式，避免误删同一用户新建的连接集合
            connections.remove(connection.userId, userConnections);
        }
    }

    /** 读取指定用户当前的连接数，仅用于日志。 */
    private int connectionCount(Long userId) {
        Set<StreamConnection> userConnections = connections.get(userId);
        return userConnections == null ? 0 : userConnections.size();
    }

    /**
     * 把消息信封转换为与列表接口一致的列表项，前端可以直接复用同一套提醒与跳转逻辑。
     * 推送的消息一定是未读状态，因此已读标记固定为 0、已读时间为空。
     */
    private MessageListItem toListItem(MessageEnvelope envelope) {
        String summary = envelope.content() == null ? "" : envelope.content().replaceAll("\\s+", " ").trim();
        if (summary.length() > MAX_SUMMARY_LENGTH) {
            summary = summary.substring(0, MAX_SUMMARY_LENGTH);
        }
        return new MessageListItem(envelope.messageId(), envelope.type().name(), envelope.type().getLabel(),
                envelope.level().name(), envelope.level().getLabel(), envelope.title(), summary,
                envelope.type().getBusinessType().name(), envelope.businessNo(), envelope.linkPath(), 0, null,
                envelope.createTime());
    }

    /**
     * 单条 SSE 连接。
     * SseEmitter 的发送不是线程安全的，业务推送与心跳可能并发，这里用实例锁把同一连接的写入串行化，
     * 否则会出现两个事件帧交叉写入、前端解析错乱。
     */
    private static final class StreamConnection {

        private final Long userId;
        private final SseEmitter emitter;
        /** 连接是否已关闭，关闭后心跳与推送直接跳过，不再向死连接写入。 */
        private volatile boolean closed = false;

        private StreamConnection(Long userId, SseEmitter emitter) {
            this.userId = userId;
            this.emitter = emitter;
        }

        /** 标记连接已关闭，供心跳与推送提前判断。 */
        private void close() {
            this.closed = true;
        }

        /** 连接是否已关闭。 */
        private boolean isClosed() {
            return closed;
        }

        /** 发送一个具名事件，返回 false 表示连接已不可写。 */
        private boolean send(String event, String data) {
            synchronized (this) {
                try {
                    emitter.send(SseEmitter.event().name(event).data(data));
                    return true;
                } catch (IOException | IllegalStateException exception) {
                    return false;
                }
            }
        }

        /** 发送一条注释行作为心跳，返回 false 表示连接已不可写。 */
        private boolean comment(String text) {
            synchronized (this) {
                try {
                    emitter.send(SseEmitter.event().comment(text));
                    return true;
                } catch (IOException | IllegalStateException exception) {
                    return false;
                }
            }
        }

        /** 结束连接；连接已被容器关闭时会抛错，这里全部吞掉。 */
        private void complete() {
            this.closed = true;
            try {
                emitter.complete();
            } catch (RuntimeException ignored) {
                // 已关闭的连接再次 complete 会抛 IllegalStateException，属正常情况
            }
        }
    }
}
