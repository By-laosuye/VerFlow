package com.laosuye.verflow.modules.release.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.system.service.AiChatClient;
import com.laosuye.verflow.modules.system.service.AiConfig;
import com.laosuye.verflow.modules.system.service.AiConfigService;
import jakarta.annotation.Resource;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 基于大模型的发布说明生成器。
 * 只在全局配置启用 AI 时被调用，任何异常都向上抛出，由编排层回退到规则实现。
 * 提示词要求模型只输出 JSON，并明确禁止编造提交中不存在的功能。
 *
 * @author laosuye
 */
@Service
public class AiReleaseNoteGenerator implements ReleaseNoteGenerator {

    private static final Logger LOGGER = LoggerFactory.getLogger(AiReleaseNoteGenerator.class);

    /** 系统提示词，约束输出结构与内容边界。 */
    private static final String SYSTEM_PROMPT = """
            你是企业内网发布平台的发布说明助手。根据给定的 Git 提交列表与变更文件，生成中文发布说明。
            要求：
            1. 只输出一个 JSON 对象，不要输出 Markdown 代码块、注释或任何解释文字。
            2. JSON 包含三个字符串字段：content、description、rollbackDescription。
            3. content 为发布内容，按“1. 类型：内容”格式编号，最多 10 条，类型可用新增功能、问题修复、性能优化、代码重构、构建调整、其他变更。
            4. description 为发布说明，写发布注意事项与影响范围，最多 5 条，按“1. 内容”编号。
            5. rollbackDescription 为回滚说明，最多 3 条，按“1. 内容”编号。
            6. 只能使用提交信息中出现的功能与变更，不得编造未出现的内容；信息不足时宁可少写。
            7. 每条不超过 60 字，三个字段各自不超过 900 字。
            8. 不要出现“本次提交”“如上所述”这类空话。
            """;
    /** 提示词中最多列出的变更文件数，避免上下文过长。 */
    private static final int MAX_PROMPT_FILES = 60;
    /** 与发布申请字段长度保持一致。 */
    private static final int MAX_FIELD_LENGTH = 1000;
    /** 压缩提交说明中的空白与控制字符。 */
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00a0\\u3000]+");
    /** 解析失败时写入日志的模型响应长度上限，够看清结构又不至于刷屏。 */
    private static final int LOG_SNIPPET_LENGTH = 200;

    /** AI 配置服务。 */
    @Autowired
    private AiConfigService aiConfigService;

    /** OpenAI 兼容协议客户端。 */
    @Autowired
    private AiChatClient aiChatClient;

    /** JSON 解析器。 */
    @Resource
    private ObjectMapper objectMapper;

    @Override
    public ReleaseNoteDraft generate(ReleaseNoteContext context) {
        AiConfig config = aiConfigService.getConfig();
        if (!config.enabled()) {
            throw new IllegalStateException("AI 生成未启用");
        }
        String raw = aiChatClient.chat(config, SYSTEM_PROMPT, buildUserPrompt(context));
        return parseDraft(raw);
    }

    /** 组装用户提示词，只包含生成所需的业务信息，不含仓库地址与凭证。 */
    private String buildUserPrompt(ReleaseNoteContext context) {
        GitCommitRange range = context.commitRange();
        StringBuilder builder = new StringBuilder();
        builder.append("应用：").append(dashIfBlank(context.applicationName())).append('\n');
        builder.append("环境：").append(dashIfBlank(context.environmentName())).append('\n');
        builder.append("计划发布主机数：").append(context.hostCount()).append('\n');
        if (range.baseResolved()) {
            builder.append("提交范围：上次成功发布的提交之后到当前分支，共 ").append(range.commitCount())
                    .append(" 条提交\n");
        } else {
            builder.append("提交范围：最近 ").append(range.commitCount())
                    .append(" 条提交（未能定位上次成功发布记录，范围可能不完整）\n");
        }
        builder.append("\n提交列表：\n");
        for (GitCommitRange.Commit commit : range.commits()) {
            builder.append("- ").append(commit.shortCommitId()).append(' ').append(normalizeMessage(commit.message()))
                    .append('\n');
        }
        Set<String> files = range.changedFiles();
        if (files != null && !files.isEmpty()) {
            builder.append("\n变更文件：\n");
            int count = 0;
            for (String file : files) {
                if (count >= MAX_PROMPT_FILES) {
                    builder.append("- 其余 ").append(files.size() - MAX_PROMPT_FILES).append(" 个文件省略\n");
                    break;
                }
                builder.append("- ").append(file).append('\n');
                count++;
            }
        }
        return builder.toString();
    }

    /** 解析模型输出；容忍 Markdown 围栏与前后多余文本，字段为空交由上层用规则结果补齐。 */
    private ReleaseNoteDraft parseDraft(String raw) {
        String json = extractJson(raw);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("AI 返回内容不是有效 JSON snippet={}", abbreviate(raw), exception);
            throw new IllegalStateException("AI 返回内容不是有效 JSON", exception);
        }
        String content = textOf(root, "content");
        String description = textOf(root, "description");
        String rollback = textOf(root, "rollbackDescription");
        // 提交范围为空时模型会遵守「不得编造」而返回空 content，这属于正常输出而非故障。
        // 只要任一字段有内容就采用，空字段由上层 fillMissing 用规则结果补齐；
        // 三个字段全空才说明模型没给出任何可用信息，此时才放弃并使用规则生成。
        if (content.isBlank() && description.isBlank() && rollback.isBlank()) {
            LOGGER.warn("AI 未返回可用发布内容 snippet={}", abbreviate(raw));
            throw new IllegalStateException("AI 未返回可用发布内容");
        }
        if (content.isBlank()) {
            LOGGER.warn("AI 未返回发布内容，将由规则结果补齐 snippet={}", abbreviate(raw));
        }
        return new ReleaseNoteDraft(limit(content), limit(description), limit(rollback), "AI");
    }

    /** 截取模型响应片段用于日志，避免整段内容刷屏；换行压平便于单行检索。 */
    private String abbreviate(String raw) {
        if (raw == null) return "";
        String text = WHITESPACE.matcher(raw).replaceAll(" ").trim();
        return text.length() <= LOG_SNIPPET_LENGTH ? text : text.substring(0, LOG_SNIPPET_LENGTH) + "…";
    }

    /** 从模型输出中截取 JSON 主体，兼容 ```json 围栏与说明性前后缀。 */
    private String extractJson(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("AI 返回内容为空");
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
            throw new IllegalStateException("AI 返回内容不是有效 JSON");
        }
        return text.substring(begin, finish + 1);
    }

    /** 读取 JSON 字段文本，缺失或非文本节点返回空串。 */
    private String textOf(JsonNode root, String field) {
        JsonNode node = root.path(field);
        return node.isMissingNode() || node.isNull() ? "" : node.asText("").trim();
    }

    /** 压缩空白，避免模型或提交说明中的换行破坏编号结构。 */
    private String normalizeMessage(String message) {
        if (message == null) return "";
        return WHITESPACE.matcher(message).replaceAll(" ").trim();
    }

    /** 空值用短横线占位，保持提示词结构稳定。 */
    private String dashIfBlank(String value) {
        return value == null || value.isBlank() ? "-" : value.trim();
    }

    /** 按字段长度上限截断，保持与发布申请保存校验一致。 */
    private String limit(String text) {
        if (text == null) return "";
        return text.length() <= MAX_FIELD_LENGTH ? text : text.substring(0, MAX_FIELD_LENGTH).trim();
    }
}
