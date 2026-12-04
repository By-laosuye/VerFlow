package com.laosuye.verflow.modules.system.service;

import com.laosuye.verflow.common.crypto.SecretCryptoService;
import com.laosuye.verflow.modules.system.dto.AiConfigRequest;
import com.laosuye.verflow.modules.system.dto.AiConfigResponse;
import com.laosuye.verflow.modules.system.dto.AiConfigTestRequest;
import com.laosuye.verflow.modules.system.dto.AiConfigTestResponse;
import com.laosuye.verflow.modules.system.entity.SystemConfig;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 智能配置服务，维护总开关、接口地址、模型与接口密钥。
 * 该配置是平台级能力，供发布说明生成等后续所有需要调用大模型的功能共用。
 * 开关打开但地址或模型缺失时视为不可用，避免出现“已启用但必然失败”的半配置状态。
 * 接口密钥使用与数据库密码相同的加密方式保存，任何接口都不回传明文。
 *
 * @author laosuye
 */
@Service
public class AiConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AiConfigService.class);

    /** 智能生成总开关。 */
    private static final String KEY_ENABLED = "AI_ENABLED";
    /** OpenAI 兼容接口地址。 */
    private static final String KEY_BASE_URL = "AI_BASE_URL";
    /** 模型名称。 */
    private static final String KEY_MODEL = "AI_MODEL";
    /** 接口密钥密文。 */
    private static final String KEY_API_KEY_CIPHER = "AI_API_KEY_CIPHER";

    private static final String DESC_ENABLED = "是否启用智能配置";
    private static final String DESC_BASE_URL = "智能配置 OpenAI 兼容接口地址";
    private static final String DESC_MODEL = "智能配置模型名称";
    private static final String DESC_API_KEY = "智能配置接口密钥密文";

    /** 连通性测试的系统提示词，要求模型不要额外发挥，只验证链路是否通。 */
    private static final String TEST_SYSTEM_PROMPT = "你是接口连通性测试助手，只按用户要求回复，不做额外解释。";
    /** 连通性测试的用户提示词，尽量短的固定回复便于判断返回值是否正常。 */
    private static final String TEST_USER_PROMPT = "请只回复：OK";

    /** 全局配置键值存储。 */
    @Autowired
    private SystemConfigStore systemConfigStore;

    /** 敏感信息加解密服务。 */
    @Autowired
    private SecretCryptoService secretCryptoService;

    /** 大模型对话客户端，测试连接复用与业务生成完全一致的调用链路。 */
    @Autowired
    private AiChatClient aiChatClient;

    /**
     * 读取当前配置，供各业务判断是否启用智能生成。
     *
     * @return 内部配置模型，接口密钥已解密
     */
    public AiConfig getConfig() {
        boolean switchOn = Boolean.parseBoolean(valueOf(KEY_ENABLED));
        String baseUrl = blankToNull(valueOf(KEY_BASE_URL));
        String model = blankToNull(valueOf(KEY_MODEL));
        String apiKey = decryptApiKey(valueOf(KEY_API_KEY_CIPHER));
        boolean enabled = switchOn && baseUrl != null && model != null;
        return new AiConfig(enabled, baseUrl, model, apiKey);
    }

    /** 读取配置页面展示数据，不返回密钥明文。 */
    public AiConfigResponse getResponse() {
        boolean switchOn = Boolean.parseBoolean(valueOf(KEY_ENABLED));
        String baseUrl = blankToNull(valueOf(KEY_BASE_URL));
        String model = blankToNull(valueOf(KEY_MODEL));
        boolean apiKeyConfigured = blankToNull(valueOf(KEY_API_KEY_CIPHER)) != null;
        boolean enabled = switchOn && baseUrl != null && model != null;
        String statusHint;
        if (!switchOn) {
            statusHint = "智能生成未启用，相关功能将使用规则生成";
        } else if (!enabled) {
            statusHint = "智能生成未生效，请补全接口地址与模型名称";
        } else if (!apiKeyConfigured) {
            statusHint = "智能生成已启用，按无密钥的内网模型调用";
        } else {
            statusHint = "智能生成已启用";
        }
        return new AiConfigResponse(switchOn, enabled, baseUrl, model, apiKeyConfigured,
                secretCryptoService.isConfigured(), statusHint);
    }

    /**
     * 保存配置；开关打开时必须提供接口地址与模型，接口密钥为空表示不修改。
     *
     * @param request 保存请求
     * @return 保存后的展示数据
     */
    @Transactional(rollbackFor = Exception.class)
    public AiConfigResponse save(AiConfigRequest request) {
        boolean switchOn = Boolean.TRUE.equals(request.enabled());
        String baseUrl = normalizeAndValidateBaseUrl(request.baseUrl(), switchOn);
        String model = blankToNull(request.model());
        if (switchOn && model == null) {
            throw new IllegalArgumentException("开启智能生成时必须填写模型名称");
        }
        String apiKeyCipher = null;
        if (Boolean.TRUE.equals(request.clearApiKey())) {
            apiKeyCipher = "";
        } else if (!isBlank(request.apiKey())) {
            if (!secretCryptoService.isConfigured()) {
                throw new IllegalArgumentException("部署环境未配置加密密钥，无法保存智能配置接口密钥");
            }
            apiKeyCipher = secretCryptoService.encrypt(request.apiKey().trim());
        }
        systemConfigStore.save(KEY_ENABLED, String.valueOf(switchOn), DESC_ENABLED);
        systemConfigStore.save(KEY_BASE_URL, baseUrl, DESC_BASE_URL);
        systemConfigStore.save(KEY_MODEL, model, DESC_MODEL);
        if (apiKeyCipher != null) {
            systemConfigStore.save(KEY_API_KEY_CIPHER, apiKeyCipher, DESC_API_KEY);
        }
        LOGGER.info("保存智能配置 switchOn={} baseUrl={} model={} keyChanged={}", switchOn, baseUrl, model,
                apiKeyCipher != null);
        return getResponse();
    }

    /**
     * 用页面当前填写的内容测试连通性，未填写的字段回落到已保存配置。
     * 测试失败属于配置问题而非系统故障，因此以 success=false 返回原因，不抛业务异常。
     *
     * @param request 待测试的地址、模型与密钥，均可为空
     * @return 测试结果，含耗时与可读说明
     */
    public AiConfigTestResponse testConnection(AiConfigTestRequest request) {
        String baseUrlRaw = isBlank(request.baseUrl()) ? valueOf(KEY_BASE_URL) : request.baseUrl();
        String model = isBlank(request.model()) ? blankToNull(valueOf(KEY_MODEL)) : request.model().trim();
        if (isBlank(baseUrlRaw) || model == null) {
            throw new IllegalArgumentException("请先填写接口地址与模型名称，再测试连接");
        }
        String baseUrl = normalizeAndValidateBaseUrl(baseUrlRaw, true);
        String apiKey = isBlank(request.apiKey())
                ? decryptApiKey(valueOf(KEY_API_KEY_CIPHER)) : request.apiKey().trim();
        AiConfig config = new AiConfig(true, baseUrl, model, apiKey);
        long startedAt = System.currentTimeMillis();
        try {
            aiChatClient.chat(config, TEST_SYSTEM_PROMPT, TEST_USER_PROMPT);
            long elapsedMs = System.currentTimeMillis() - startedAt;
            LOGGER.info("智能配置连通性测试成功 model={} elapsedMs={}", model, elapsedMs);
            return new AiConfigTestResponse(true, elapsedMs, model, "连接成功，模型已正常返回内容");
        } catch (RuntimeException exception) {
            long elapsedMs = System.currentTimeMillis() - startedAt;
            LOGGER.warn("智能配置连通性测试失败 model={} elapsedMs={} reason={}", model, elapsedMs,
                    exception.getMessage());
            return new AiConfigTestResponse(false, elapsedMs, model, resolveTestFailureMessage(exception));
        }
    }

    /** 把底层调用异常翻译成可操作的提示，避免页面只显示「调用失败」。 */
    private String resolveTestFailureMessage(RuntimeException exception) {
        String message = isBlank(exception.getMessage()) ? "连接测试失败" : exception.getMessage();
        if (message.contains("401") || message.contains("403")) {
            return message + "，请检查接口密钥是否正确";
        }
        if (message.contains("404")) {
            return message + "，请确认接口地址是否填写到 /v1";
        }
        // 地址不通与响应过慢要分开提示：前者是网络或端口问题，后者多是模型未加载或推理排队
        if (hasCause(exception, ConnectException.class)) {
            return "无法连接模型服务，请确认服务已启动、端口可访问且地址填写正确";
        }
        if (hasCause(exception, SocketTimeoutException.class)) {
            return "等待模型响应超时（建连上限 " + AiChatClient.connectTimeoutSeconds() + " 秒，读取上限 "
                    + AiChatClient.readTimeoutSeconds() + " 秒），请确认模型已加载完成、推理服务未排队阻塞";
        }
        if (hasCause(exception, UnknownHostException.class)) {
            return "模型服务地址无法解析，请检查主机名或改用 IP 地址";
        }
        return message;
    }

    /** 沿异常链判断是否由指定类型（含子类）引起，底层异常常被包装多层后再抛出。 */
    private boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable cause = throwable;
        while (cause != null) {
            if (type.isInstance(cause)) return true;
            cause = cause.getCause();
        }
        return false;
    }

    /** 读取配置值，不存在时返回空串，避免调用处反复判空。 */
    private String valueOf(String configKey) {
        SystemConfig config = systemConfigStore.findByKey(configKey);
        return config == null || config.getConfigValue() == null ? "" : config.getConfigValue();
    }

    /** 解密接口密钥，密钥缺失或解密失败时按未配置处理，由调用方决定是否降级。 */
    private String decryptApiKey(String cipher) {
        if (isBlank(cipher)) return null;
        try {
            return secretCryptoService.decrypt(cipher);
        } catch (IllegalStateException exception) {
            LOGGER.warn("AI 接口密钥解密失败，按未配置处理", exception);
            return null;
        }
    }

    /** 规范化并校验接口地址：限定 http(s)、拒绝内嵌账号密码，缺省路径时补 /v1。 */
    private String normalizeAndValidateBaseUrl(String raw, boolean switchOn) {
        String value = blankToNull(raw);
        if (value == null) {
            if (switchOn) throw new IllegalArgumentException("开启智能生成时必须填写接口地址");
            return null;
        }
        String normalized = value;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        URI uri;
        try {
            uri = new URI(normalized);
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("AI 接口地址格式不合法，请填写完整地址");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("AI 接口地址必须以 http:// 或 https:// 开头");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("AI 接口地址缺少主机名，请填写形如 http://10.0.0.8:11434/v1 的地址");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("AI 接口地址不能包含账号密码，请改用接口密钥配置");
        }
        String path = uri.getPath();
        if (path == null || path.isBlank() || "/".equals(path)) {
            normalized = normalized + "/v1";
        }
        return normalized;
    }

    /** 空白字符串统一转为 null。 */
    private String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    /** 判断字符串是否为空白。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
