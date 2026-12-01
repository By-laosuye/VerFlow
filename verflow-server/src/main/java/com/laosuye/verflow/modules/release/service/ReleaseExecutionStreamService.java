package com.laosuye.verflow.modules.release.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionResponse;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 发布执行实时推送服务。
 * 通过 SSE 把执行进度与增量日志直接推送给执行页,避免前端高频轮询;
 * 每条连接使用独立虚拟线程,按固定间隔比对进度快照并读取日志增量,只在内容变化时发送。
 * 推送内容均为只读快照,不接受客户端传入命令或路径。
 *
 * @author laosuye
 */
@Service
public class ReleaseExecutionStreamService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseExecutionStreamService.class);
    /** 进度与日志的推送间隔。 */
    private static final long PUSH_INTERVAL_MILLIS = 500L;
    /** 心跳注释间隔,避免代理层因长时间无数据断开连接。 */
    private static final long HEARTBEAT_INTERVAL_MILLIS = 15_000L;
    /** 单条连接最长持续时间,超时后由前端自动重连。 */
    private static final long MAX_STREAM_MILLIS = Duration.ofHours(2).toMillis();
    /** 单轮推送最多补齐的日志分片数。 */
    private static final int MAX_LOG_CHUNKS_PER_ROUND = 8;
    /** 终态集合,进入终态且日志读取完成后结束推送。 */
    private static final List<String> TERMINAL_STATUSES = List.of("成功", "失败", "已取消", "超时");

    /** 发布执行服务,复用执行详情与日志增量读取能力。 */
    @Autowired
    private ReleaseExecutionService releaseExecutionService;
    /** JSON 序列化器,用于推送结构化事件数据。 */
    @Autowired
    private ObjectMapper objectMapper;

    /** 推送线程池,每条连接一个虚拟线程。 */
    private final ExecutorService streamExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /** 应用停止时中断所有推送线程。 */
    @PreDestroy
    public void shutdown() {
        streamExecutor.shutdownNow();
    }

    /**
     * 建立一条发布执行事件流。
     *
     * @param releaseApplicationId 发布申请主键
     * @param offset 客户端已读取的日志字节偏移量
     * @return SSE 连接
     */
    public SseEmitter stream(Long releaseApplicationId, long offset) {
        // 0 表示不设置容器级超时,由推送循环在终态或达到最长持续时间后主动结束
        SseEmitter emitter = new SseEmitter(0L);
        AtomicBoolean closed = new AtomicBoolean(false);
        emitter.onCompletion(() -> closed.set(true));
        emitter.onTimeout(() -> closed.set(true));
        emitter.onError(throwable -> closed.set(true));
        streamExecutor.execute(() -> pushLoop(releaseApplicationId, Math.max(0L, offset), emitter, closed));
        return emitter;
    }

    /** 持续推送进度与日志增量,客户端断开或执行结束后退出。 */
    private void pushLoop(Long releaseApplicationId, long initialOffset, SseEmitter emitter, AtomicBoolean closed) {
        long logOffset = initialOffset;
        String lastProgressJson = null;
        long lastHeartbeatAt = System.currentTimeMillis();
        long deadline = System.currentTimeMillis() + MAX_STREAM_MILLIS;
        try {
            while (!closed.get() && System.currentTimeMillis() < deadline) {
                ReleaseExecutionResponse progress = releaseExecutionService.get(releaseApplicationId);
                String progressJson = objectMapper.writeValueAsString(progress);
                if (!progressJson.equals(lastProgressJson)) {
                    emitter.send(SseEmitter.event().name("progress").data(progressJson));
                    lastProgressJson = progressJson;
                }
                BuildTaskLogResponse chunk;
                boolean logFinished = false;
                // 单轮最多补齐 8 个分片，历史日志较大时也能快速追上最新输出
                for (int round = 0; round < MAX_LOG_CHUNKS_PER_ROUND; round++) {
                    chunk = releaseExecutionService.readLog(releaseApplicationId, logOffset);
                    if (chunk.nextOffset() <= logOffset) {
                        logFinished = chunk.finished();
                        break;
                    }
                    logOffset = chunk.nextOffset();
                    emitter.send(SseEmitter.event().name("log").data(objectMapper.writeValueAsString(chunk)));
                    logFinished = chunk.finished();
                    if (logFinished) break;
                }
                if (TERMINAL_STATUSES.contains(progress.status()) && logFinished) {
                    emitter.send(SseEmitter.event().name("done").data("{\"finished\":true}"));
                    emitter.complete();
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastHeartbeatAt >= HEARTBEAT_INTERVAL_MILLIS) {
                    emitter.send(SseEmitter.event().comment("ping"));
                    lastHeartbeatAt = now;
                }
                Thread.sleep(PUSH_INTERVAL_MILLIS);
            }
            emitter.complete();
        } catch (IOException | IllegalStateException exception) {
            // 浏览器关闭页面或网络中断属于正常结束,不按异常处理
            LOGGER.debug("发布执行事件流已关闭 releaseApplicationId={} message={}", releaseApplicationId,
                    exception.getMessage());
            emitter.complete();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            emitter.complete();
        } catch (RuntimeException exception) {
            LOGGER.warn("发布执行事件流推送失败 releaseApplicationId={}", releaseApplicationId, exception);
            try {
                emitter.completeWithError(exception);
            } catch (RuntimeException ignored) {
                // 连接已关闭时 completeWithError 会再次抛错,忽略即可
            }
        }
    }
}
