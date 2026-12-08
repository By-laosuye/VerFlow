package com.laosuye.verflow.common.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 操作日志脱敏与截断工具。字段名黑名单大小写不敏感、包含即匹配；
 * 命中字段的值统一替换为 ******，SQL 正文只保留长度与前 200 字符摘要。
 *
 * @author laosuye
 */
public final class OperationLogSanitizer {

    /** 命中即脱敏的字段名片段。 */
    private static final Set<String> SENSITIVE_FIELD_FRAGMENTS = Set.of(
            "password", "pwd", "secret", "key", "token", "privatekey",
            "cipher", "credential", "jwtsecret", "authorization");

    /** 需要保留长度与摘要的长文本字段。 */
    private static final Set<String> SQL_FIELD_FRAGMENTS = Set.of("sqlcontent", "sqlscript");

    private static final String MASK = "******";

    /** 匹配日志中的 key=value 凭据片段。 */
    private static final Pattern CREDENTIAL_PATTERN =
            Pattern.compile("(?i)\\b(password|pwd|secret|token|privatekey|authorization)\\s*[:=]\\s*[^\\s,;}&]+");

    /** 匹配日志中的 JDBC 连接串。 */
    private static final Pattern JDBC_PATTERN =
            Pattern.compile("(?i)jdbc:[a-z0-9]+://[^\\s,;}]+");

    /** 匹配 URL 中内嵌的账号密码，例如 https://user:token@host/path。 */
    private static final Pattern URL_USERINFO_PATTERN =
            Pattern.compile("(?i)(https?://)[^\\s/@]+:[^\\s/@]+@");

    private static final int SQL_PREVIEW_LENGTH = 200;
    private static final int DETAIL_MAX_LENGTH = 4000;

    private OperationLogSanitizer() {
    }

    /** 将对象序列化为 JSON 后按黑名单脱敏，并限制总长度。 */
    public static String summarizeBody(Object body, ObjectMapper objectMapper) {
        if (body == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.valueToTree(body);
            sanitizeNode(node);
            return truncate(objectMapper.writeValueAsString(node), DETAIL_MAX_LENGTH);
        } catch (Exception exception) {
            // 序列化失败不能影响业务，只留一个占位提示
            return "[请求体摘要生成失败]";
        }
    }

    /** 将 multipart 文件转为不含内容的摘要。 */
    public static Map<String, Object> summarizeFile(String originalFilename, long size, String contentType) {
        return Map.of(
                "filename", originalFilename == null ? "" : truncate(originalFilename, 255),
                "size", size,
                "contentType", contentType == null ? "" : truncate(contentType, 64));
    }

    /** 失败原因脱敏：先剥离控制字符，再去掉连接串与凭据片段，最后压平换行。 */
    public static String sanitizeError(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        String text = LogTextSanitizer.sanitize(message)
                .replaceAll("[\\r\\n]+", " ")
                .trim();
        text = CREDENTIAL_PATTERN.matcher(text).replaceAll("$1=" + MASK);
        text = JDBC_PATTERN.matcher(text).replaceAll("jdbc:" + MASK);
        return truncate(text, 500);
    }

    /**
     * 长文本脱敏，保留换行结构，供送入大模型的日志片段使用。
     * 复用凭据、连接串与 URL 账号黑名单，避免把敏感信息带出平台；
     * 超长时保留尾部，因为失败线索通常出现在日志末尾。
     *
     * @param text 原始文本
     * @param maxLength 最大保留字符数
     * @return 脱敏后的文本，空值返回空串
     */
    public static String sanitizePromptText(String text, int maxLength) {
        if (text == null || text.isBlank()) return "";
        String cleaned = LogTextSanitizer.sanitize(text);
        cleaned = CREDENTIAL_PATTERN.matcher(cleaned).replaceAll("$1=" + MASK);
        cleaned = JDBC_PATTERN.matcher(cleaned).replaceAll("jdbc:" + MASK);
        cleaned = URL_USERINFO_PATTERN.matcher(cleaned).replaceAll("$1" + MASK + "@");
        return cleaned.length() <= maxLength ? cleaned : cleaned.substring(cleaned.length() - maxLength);
    }

    /** 按上限截断字符串；超限追加「…（已截断）」。 */
    public static String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, Math.max(0, maxLength - 8)) + "…（已截断）";
    }

    /** 递归遍历 JSON 树，按字段名黑名单脱敏。 */
    private static void sanitizeNode(JsonNode node) {
        if (node instanceof ObjectNode objectNode) {
            Iterator<Map.Entry<String, JsonNode>> fields = objectNode.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String fieldName = entry.getKey();
                String normalized = fieldName.toLowerCase(Locale.ROOT);
                if (containsFragment(normalized, SENSITIVE_FIELD_FRAGMENTS)) {
                    objectNode.put(fieldName, MASK);
                } else if (containsFragment(normalized, SQL_FIELD_FRAGMENTS) && entry.getValue().isTextual()) {
                    String sql = entry.getValue().asText();
                    String preview = sql.length() <= SQL_PREVIEW_LENGTH
                            ? sql : sql.substring(0, SQL_PREVIEW_LENGTH) + "…";
                    objectNode.put(fieldName, "长度=" + sql.length() + "，摘要=" + preview);
                } else {
                    sanitizeNode(entry.getValue());
                }
            }
        } else if (node instanceof ArrayNode arrayNode) {
            for (JsonNode item : arrayNode) {
                sanitizeNode(item);
            }
        }
    }

    private static boolean containsFragment(String normalized, Set<String> fragments) {
        for (String fragment : fragments) {
            if (normalized.contains(fragment)) {
                return true;
            }
        }
        return false;
    }
}
