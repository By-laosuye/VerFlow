package com.laosuye.verflow.modules.message.service;

import com.laosuye.verflow.common.support.OperationLogSanitizer;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.enums.MessageType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 消息内容渲染器。按事件类型生成标题、正文与站内跳转路径，是消息文案的唯一出口。
 * <p>
 * 两条硬规则：
 * 1. 正文只写人需要知道的信息：应用、环境、版本号、结果、耗时、失败摘要；不写包路径、主机地址、脚本全文与日志片段。
 * 2. 跳转路径只允许内置白名单前缀与白名单查询参数，失败类消息必须带定位参数，不接受任何外部传入的 URL。
 *
 * @author laosuye
 */
@Component
public class MessageTemplateRenderer {

    /** 标题最大长度，与数据库字段保持一致。 */
    private static final int MAX_TITLE_LENGTH = 128;
    /** 正文最大长度，与设计文档约定保持一致。 */
    private static final int MAX_CONTENT_LENGTH = 2000;
    /** 失败摘要最大长度，正文里只保留最能说明问题的一段。 */
    private static final int MAX_SUMMARY_LENGTH = 200;

    /** 允许的站内跳转路径前缀。 */
    private static final Set<String> ALLOWED_PATH_PREFIXES = Set.of("/release-applications/", "/build-configs",
            "/scheduled-tasks");
    /** 允许保留的查询参数键。 */
    private static final Set<String> ALLOWED_QUERY_KEYS = Set.of("focus", "hostId", "taskNo");
    /** 允许的定位类型。 */
    private static final Set<String> ALLOWED_FOCUS_VALUES = Set.of("failure", "db");
    /** 业务编号只允许字母、数字、下划线与短横线。 */
    private static final String SAFE_CODE_PATTERN = "[A-Za-z0-9_-]{1,64}";

    /**
     * 渲染消息内容。
     *
     * @param command 消息投递命令
     * @return 渲染后的标题、正文与跳转路径
     */
    public RenderedMessage render(MessageCommand command) {
        String subject = formatSubject(command.applicationName(), command.environmentName());
        String title = truncate(command.type().getLabel() + "：" + subject, MAX_TITLE_LENGTH);
        String content = truncate(buildContent(command), MAX_CONTENT_LENGTH);
        return new RenderedMessage(title, content, buildLinkPath(command));
    }

    /**
     * 组装正文。不同事件类型只是字段组合不同，统一用「键：值」逐行输出，便于阅读与复制。
     */
    private String buildContent(MessageCommand command) {
        MessageType type = command.type();
        StringBuilder builder = new StringBuilder();
        appendLine(builder, "应用", blankToDash(command.applicationName()));
        appendLine(builder, "环境", blankToDash(command.environmentName()));
        if (hasText(command.versionNo())) {
            appendLine(builder, "版本", command.versionNo());
        }
        if (hasText(command.businessNo())) {
            String codeLabel = command.businessType() == MessageBusinessType.BUILD_TASK ? "打包任务"
                    : command.businessType() == MessageBusinessType.SCHEDULED_TASK ? "任务编号" : "执行编号";
            appendLine(builder, codeLabel, command.businessNo());
        }
        appendLine(builder, "结果", resultText(type));
        if (command.durationSeconds() != null) {
            appendLine(builder, "耗时", formatDuration(command.durationSeconds()));
        }
        appendCountLine(builder, command, type);
        if (hasText(command.failureSummary())) {
            appendLine(builder, "原因", sanitizeSummary(command.failureSummary()));
        }
        if (type == MessageType.DB_SCRIPT_FAILED) {
            appendLine(builder, "提示", "数据库脚本失败不阻断主机部署，请修正脚本后重新执行");
        }
        return builder.toString().trim();
    }

    /**
     * 输出数量行。发布按主机统计，脚本按条数统计，打包类消息没有数量概念。
     */
    private void appendCountLine(StringBuilder builder, MessageCommand command, MessageType type) {
        if (type == MessageType.DB_SCRIPT_FAILED) {
            if (command.totalCount() != null) {
                appendLine(builder, "脚本", "共 " + command.totalCount() + " 条，失败 "
                        + (command.failedCount() == null ? 0 : command.failedCount()) + " 条");
            }
            return;
        }
        if (command.businessType() == MessageBusinessType.BUILD_TASK || command.totalCount() == null) {
            return;
        }
        appendLine(builder, "主机", "共 " + command.totalCount() + " 台，失败 "
                + (command.failedCount() == null ? 0 : command.failedCount()) + " 台");
    }

    /**
     * 生成站内跳转路径。
     * 失败类消息必须带 focus 参数直达失败位置，成功类消息回到执行页概览；
     * 打包消息定位到构建配置页的打包记录。
     */
    private String buildLinkPath(MessageCommand command) {
        MessageType type = command.type();
        String raw;
        if (type == MessageType.BUILD_SUCCESS || type == MessageType.BUILD_FAILED) {
            if (command.applicationId() == null) {
                return null;
            }
            raw = "/build-configs?applicationId=" + command.applicationId();
            if (hasText(command.businessNo())) {
                raw += "&taskNo=" + command.businessNo();
            }
        } else if (command.businessType() == MessageBusinessType.SCHEDULED_TASK) {
            raw = "/scheduled-tasks?taskNo=" + command.businessNo();
        } else {
            if (command.businessId() == null) {
                return null;
            }
            raw = "/release-applications/" + command.businessId() + "/execution";
            if (type == MessageType.DB_SCRIPT_FAILED) {
                raw += "?focus=db";
            } else if (type.isFailure()) {
                raw += "?focus=failure";
                if (command.failureHostId() != null) {
                    raw += "&hostId=" + command.failureHostId();
                }
            }
        }
        return sanitizeLinkPath(raw);
    }

    /**
     * 跳转路径双白名单校验：路径前缀必须命中内置白名单，查询参数只保留 focus、hostId、taskNo，
     * 值不合法时丢弃该参数而不是整条链接，避免拼接型注入。
     *
     * @param raw 渲染得到的原始路径
     * @return 校验后的路径，完全不可信时返回 null
     */
    private String sanitizeLinkPath(String raw) {
        if (raw == null || raw.isBlank() || raw.contains("\\") || raw.contains("//")) {
            return null;
        }
        int queryIndex = raw.indexOf('?');
        String path = queryIndex < 0 ? raw : raw.substring(0, queryIndex);
        boolean pathAllowed = ALLOWED_PATH_PREFIXES.stream().anyMatch(path::startsWith);
        if (!pathAllowed) {
            return null;
        }
        if (queryIndex < 0) {
            return path;
        }
        Map<String, String> kept = new LinkedHashMap<>();
        for (String pair : raw.substring(queryIndex + 1).split("&")) {
            int equalsIndex = pair.indexOf('=');
            if (equalsIndex <= 0) {
                continue;
            }
            String key = pair.substring(0, equalsIndex);
            String value = pair.substring(equalsIndex + 1);
            if (!ALLOWED_QUERY_KEYS.contains(key) || !isSafeQueryValue(key, value)) {
                continue;
            }
            kept.put(key, value);
        }
        if (kept.isEmpty()) {
            return path;
        }
        StringBuilder builder = new StringBuilder(path).append('?');
        boolean first = true;
        for (Map.Entry<String, String> entry : kept.entrySet()) {
            if (!first) {
                builder.append('&');
            }
            builder.append(entry.getKey()).append('=').append(entry.getValue());
            first = false;
        }
        return builder.toString();
    }

    /** 查询参数值校验：focus 只允许内置定位类型，hostId 必须是数字，taskNo 必须是平台生成的编号。 */
    private boolean isSafeQueryValue(String key, String value) {
        return switch (key) {
            case "focus" -> ALLOWED_FOCUS_VALUES.contains(value);
            case "hostId" -> value.chars().allMatch(Character::isDigit);
            case "taskNo" -> value.matches(SAFE_CODE_PATTERN);
            default -> false;
        };
    }

    /** 标题主体：应用名 · 环境名，缺失时用占位符，避免出现「： · 」。 */
    private String formatSubject(String applicationName, String environmentName) {
        String application = hasText(applicationName) ? applicationName : "未知应用";
        return hasText(environmentName) ? application + " · " + environmentName : application;
    }

    /** 结果文案：直接取事件类型去掉前缀后的动作，保证与页面状态用词一致。 */
    private String resultText(MessageType type) {
        return switch (type) {
            case RELEASE_SUCCESS, BUILD_SUCCESS -> "成功";
            case RELEASE_FAILED, BUILD_FAILED -> "失败";
            case RELEASE_TIMEOUT -> "超时";
            case RELEASE_CANCELLED -> "已取消";
            case DB_SCRIPT_FAILED -> "数据库脚本执行失败，主机部署继续执行";
            case TASK_RECOVERED -> "服务重启导致任务中断，已收敛为失败";
            case SCHEDULE_SUCCESS -> "定时任务执行成功";
            case SCHEDULE_RETRY -> "定时任务执行失败，将自动重试";
            case SCHEDULE_FAILED -> "定时任务执行失败，已停止";
        };
    }

    /** 耗时格式化：不足一分钟按秒展示，超过一分钟按「分 秒」展示，避免长任务显示成巨大秒数。 */
    private String formatDuration(int seconds) {
        if (seconds < 60) {
            return seconds + " 秒";
        }
        return seconds / 60 + " 分 " + seconds % 60 + " 秒";
    }

    /** 失败摘要复用操作日志的脱敏口径：去掉凭据、连接串与换行，再截断。 */
    private String sanitizeSummary(String summary) {
        String sanitized = OperationLogSanitizer.sanitizeError(summary);
        if (sanitized == null || sanitized.isBlank()) {
            return "详见执行日志";
        }
        return truncate(sanitized, MAX_SUMMARY_LENGTH);
    }

    private void appendLine(StringBuilder builder, String key, String value) {
        builder.append(key).append("：").append(value).append('\n');
    }

    private String blankToDash(String value) {
        return hasText(value) ? value : "-";
    }

    private String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength - 1) + "…";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 渲染结果。
     *
     * @param title 消息标题
     * @param content 消息正文
     * @param linkPath 站内跳转路径，无法安全渲染时为空
     */
    public record RenderedMessage(String title, String content, String linkPath) {
    }
}
