package com.laosuye.verflow.modules.system.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * OpenAI 兼容协议的对话客户端，只承载单轮文本补全。
 * 属于平台级智能能力，供发布说明生成、配置连通性测试等所有需要大模型的功能共用；
 * 不引入额外框架依赖，换服务商时只需调整智能配置中的地址与模型。
 * 日志只记录耗时、状态码与文本长度，不输出提交内容与接口密钥。
 *
 * @author laosuye
 */
@Service
public class AiChatClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(AiChatClient.class);

    /** 建立连接超时，内网模型通常毫秒级响应，留出跨网段建连的余量。 */
    private static final int CONNECT_TIMEOUT_MILLIS = 10000;
    /**
     * 读取响应超时。
     * 实测生成一次发布说明约 10s，而分析条数上限 50 条时提示词会成倍变长，
     * 原 20s 余量偏紧：模型仍在正常出字却会被提前判超时并降级为规则生成。
     * 此处放宽到 60s，同时前端草稿接口超时已设为 120s，保证不会由前端先行中断。
     */
    private static final int READ_TIMEOUT_MILLIS = 60000;
    /** 补充说明类任务不需要发散，温度固定为较低值。 */
    private static final double TEMPERATURE = 0.2;

    /** JSON 解析器。 */
    @Resource
    private ObjectMapper objectMapper;

    /** 固定超时的 HTTP 客户端，不复用全局默认配置，避免受其他模块影响。 */
    private final RestClient restClient;

    public AiChatClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        factory.setReadTimeout(READ_TIMEOUT_MILLIS);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 建连超时秒数，供上层提示文案复用，避免两处数字各写一份导致不一致。 */
    public static int connectTimeoutSeconds() {
        return CONNECT_TIMEOUT_MILLIS / 1000;
    }

    /** 读取超时秒数，供上层提示文案复用。 */
    public static int readTimeoutSeconds() {
        return READ_TIMEOUT_MILLIS / 1000;
    }

    /**
     * 发起一次单轮对话，返回模型输出的原始文本。
     *
     * @param config AI 配置，包含地址、模型与可选的接口密钥
     * @param systemPrompt 系统提示词
     * @param userPrompt 用户提示词
     * @return 模型返回的文本内容
     */
    public String chat(AiConfig config, String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.model());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        body.put("temperature", TEMPERATURE);
        body.put("stream", false);
        String url = config.baseUrl() + "/chat/completions";
        long startedAt = System.currentTimeMillis();
        String raw;
        try {
            raw = restClient.post()
                    .uri(URI.create(url))
                    .headers(headers -> {
                        headers.setContentType(MediaType.APPLICATION_JSON);
                        if (config.apiKey() != null && !config.apiKey().isBlank()) {
                            headers.setBearerAuth(config.apiKey());
                        }
                    })
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            LOGGER.warn("AI 接口返回异常 status={} elapsedMs={}", exception.getStatusCode().value(),
                    System.currentTimeMillis() - startedAt);
            throw new IllegalStateException("AI 接口返回 " + exception.getStatusCode().value(), exception);
        } catch (RestClientException exception) {
            LOGGER.warn("AI 接口调用失败 elapsedMs={}", System.currentTimeMillis() - startedAt, exception);
            throw new IllegalStateException("AI 接口调用失败", exception);
        }
        String content = extractContent(raw);
        LOGGER.info("AI 接口调用完成 elapsedMs={} promptChars={} responseChars={}",
                System.currentTimeMillis() - startedAt, systemPrompt.length() + userPrompt.length(),
                content.length());
        return content;
    }

    /** 从 OpenAI 兼容响应中取出首个候选的文本内容。 */
    private String extractContent(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("AI 接口返回为空");
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.asText().isBlank()) {
                throw new IllegalStateException("AI 接口未返回有效内容");
            }
            return content.asText();
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("AI 接口返回内容无法解析", exception);
        }
    }
}
