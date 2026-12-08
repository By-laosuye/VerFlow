package com.laosuye.verflow.modules.release.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.support.OperationLogSanitizer;
import com.laosuye.verflow.modules.release.dto.ReleaseAiDiagnosisResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseLogContentResponse;
import com.laosuye.verflow.modules.system.service.AiChatClient;
import com.laosuye.verflow.modules.system.service.AiConfig;
import com.laosuye.verflow.modules.system.service.AiConfigService;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 发布失败智能诊断服务。
 * 复用平台现有的 AI 配置与对话客户端，把脱敏后的失败快照与日志尾部交给模型，
 * 返回最可能原因与排查建议。只读接口，不写库、不改发布状态、不触发任何远程操作。
 *
 * @author laosuye
 */
@Service
public class ReleaseAiDiagnosisService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseAiDiagnosisService.class);

    /** 系统提示词：约束输出结构、禁止编造与敏感信息外泄。 */
    private static final String SYSTEM_PROMPT = """
            你是企业内网发布平台的发布失败诊断助手。只根据给定的失败原因、步骤状态和日志片段分析，不假设未提供的信息。
            要求：
            1. 只输出一个 JSON 对象，不要输出 Markdown 代码块、注释或任何解释文字。
            2. JSON 包含两个字段：summary（最可能原因，字符串，不超过 120 字）和 actions（排查建议，字符串数组，最多 3 条，每条不超过 60 字）。
            3. 不得编造日志中不存在的事实；信息不足时 summary 写“日志信息不足，无法判断”，actions 给出通用排查方向。
            4. 不输出仓库地址、密码、Token、私钥、数据库连接串等敏感信息，即使日志中出现也只描述问题类型而非原文。
            5. 不使用客套话，不重复题目，直接给结论。
            """;

    /** 送入提示词的日志尾部最大字符数，避免上下文过长拖慢响应。 */
    private static final int MAX_LOG_CHARS = 8000;
    /** 原因摘要长度上限。 */
    private static final int MAX_SUMMARY_LENGTH = 120;
    /** 单条建议长度上限。 */
    private static final int MAX_ACTION_LENGTH = 60;
    /** 最多返回的建议条数。 */
    private static final int MAX_ACTIONS = 3;
    /** 解析失败时写入日志的模型响应长度上限。 */
    private static final int LOG_SNIPPET_LENGTH = 200;
    /** 压缩空白，避免模型输出中的换行破坏结构。 */
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00a0\\u3000]+");

    /** AI 配置服务。 */
    @Autowired
    private AiConfigService aiConfigService;
    /** OpenAI 兼容协议客户端。 */
    @Autowired
    private AiChatClient aiChatClient;
    /** 发布执行查询服务。 */
    @Autowired
    private ReleaseExecutionService releaseExecutionService;
    /** JSON 解析器。 */
    @Resource
    private ObjectMapper objectMapper;

    /**
     * 对一条失败或超时的发布执行生成诊断。
     *
     * @param releaseApplicationId 发布申请主键
     * @return 诊断结果
     */
    public ReleaseAiDiagnosisResponse diagnose(Long releaseApplicationId) {
        AiConfig config = aiConfigService.getConfig();
        if (!config.enabled()) {
            throw new IllegalStateException("智能诊断未启用，请先在全局配置中启用");
        }
        ReleaseExecutionResponse execution = releaseExecutionService.get(releaseApplicationId);
        if (!"失败".equals(execution.status()) && !"超时".equals(execution.status())) {
            throw new IllegalStateException("仅失败或超时的发布可以诊断");
        }
        String raw = aiChatClient.chat(config, SYSTEM_PROMPT, buildUserPrompt(execution));
        return parseResponse(raw);
    }

    /** 组装用户提示词，只包含诊断所需的业务上下文与脱敏日志尾部。 */
    private String buildUserPrompt(ReleaseExecutionResponse execution) {
        StringBuilder builder = new StringBuilder();
        builder.append("应用：").append(dash(execution.applicationName())).append('\n');
        builder.append("环境：").append(dash(execution.environmentName())).append('\n');
        builder.append("版本：").append(dash(execution.versionNo())).append('\n');
        builder.append("任务类型：").append("ROLLBACK".equals(execution.taskType()) ? "回滚发布" : "常规发布").append('\n');
        builder.append("状态：").append(dash(execution.status())).append('\n');
        builder.append("失败步骤：").append(dash(execution.currentStepName())).append('\n');
        builder.append("失败原因：").append(dash(execution.failureReason())).append('\n');
        builder.append("失败主机数：").append(execution.failedHostCount()).append('\n');
        if (execution.dbScripts() != null && execution.dbScripts().failedCount() > 0) {
            builder.append("数据库脚本：本次有 ").append(execution.dbScripts().failedCount())
                    .append(" 条执行失败（脚本失败不阻断主机部署）\n");
        }
        builder.append("\n日志尾部：\n").append(loadSanitizedLogTail(execution.releaseApplicationId())).append('\n');
        return builder.toString();
    }

    /** 读取并脱敏日志尾部；读取失败时降级为空日志，不影响诊断请求本身。 */
    private String loadSanitizedLogTail(Long releaseApplicationId) {
        String content = null;
        try {
            ReleaseLogContentResponse log = releaseExecutionService.readFullLog(releaseApplicationId);
            content = log == null ? null : log.content();
        } catch (IOException exception) {
            LOGGER.warn("读取发布日志用于诊断失败 releaseApplicationId={}", releaseApplicationId, exception);
        }
        return OperationLogSanitizer.sanitizePromptText(content, MAX_LOG_CHARS);
    }

    /** 解析模型输出；容忍 Markdown 围栏与前后多余文本，字段全空视为失败。 */
    private ReleaseAiDiagnosisResponse parseResponse(String raw) {
        JsonNode root;
        try {
            root = objectMapper.readTree(extractJson(raw));
        } catch (JsonProcessingException exception) {
            LOGGER.warn("AI 诊断返回内容不是有效 JSON snippet={}", abbreviate(raw), exception);
            throw new IllegalStateException("AI 诊断返回内容不是有效 JSON", exception);
        }
        String summary = limit(textOf(root, "summary"), MAX_SUMMARY_LENGTH);
        List<String> actions = new ArrayList<>();
        JsonNode actionsNode = root.path("actions");
        if (actionsNode.isArray()) {
            for (JsonNode item : actionsNode) {
                if (actions.size() >= MAX_ACTIONS) break;
                String action = limit(item.asText(""), MAX_ACTION_LENGTH);
                if (!action.isBlank()) actions.add(action);
            }
        }
        if (summary.isBlank() && actions.isEmpty()) {
            LOGGER.warn("AI 诊断未返回可用内容 snippet={}", abbreviate(raw));
            throw new IllegalStateException("AI 诊断未返回可用内容");
        }
        if (summary.isBlank()) summary = "日志信息不足，无法判断";
        return new ReleaseAiDiagnosisResponse(summary, actions, "AI");
    }

    /** 从模型输出中截取 JSON 主体，兼容 ```json 围栏与说明性前后缀。 */
    private String extractJson(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("AI 诊断返回内容为空");
        }
        String text = raw.trim();
        int fenceStart = text.indexOf("```");
        if (fenceStart >= 0) {
            int contentStart = text.indexOf('\n', fenceStart);
            int fenceEnd = text.lastIndexOf("```");
            if (contentStart > 0 && fenceEnd > contentStart) {
                text = text.substring(contentStart + 1, fenceEnd).trim();
            }
        }
        int begin = text.indexOf('{');
        int finish = text.lastIndexOf('}');
        if (begin < 0 || finish <= begin) {
            throw new IllegalStateException("AI 诊断返回内容不是有效 JSON");
        }
        return text.substring(begin, finish + 1);
    }

    /** 读取 JSON 字段文本，缺失或非文本节点返回空串。 */
    private String textOf(JsonNode root, String field) {
        JsonNode node = root.path(field);
        return node.isMissingNode() || node.isNull() ? "" : node.asText("").trim();
    }

    /** 按上限截断字符串，避免模型输出过长撑坏页面布局。 */
    private String limit(String text, int maxLength) {
        if (text == null) return "";
        String normalized = WHITESPACE.matcher(text).replaceAll(" ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength).trim();
    }

    /** 截取模型响应片段用于日志，避免整段内容刷屏。 */
    private String abbreviate(String raw) {
        if (raw == null) return "";
        String text = WHITESPACE.matcher(raw).replaceAll(" ").trim();
        return text.length() <= LOG_SNIPPET_LENGTH ? text : text.substring(0, LOG_SNIPPET_LENGTH) + "…";
    }

    /** 空值用短横线占位，保持提示词结构稳定。 */
    private String dash(String value) {
        return value == null || value.isBlank() ? "-" : value.trim();
    }
}
