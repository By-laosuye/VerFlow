package com.laosuye.verflow.modules.release.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 基于提交信息的规则化发布说明生成器。
 * 不依赖外部服务，任何情况下都能产出草稿，作为 AI 生成不可用时的兜底实现。
 * 归类依据是约定式提交前缀；无法识别前缀的提交归入其他变更，不做猜测性改写。
 *
 * @author laosuye
 */
@Service
public class RuleBasedReleaseNoteGenerator implements ReleaseNoteGenerator {

    /** 约定式提交格式：type(scope): subject，scope 与前缀均可缺省。 */
    private static final Pattern CONVENTIONAL_COMMIT = Pattern.compile(
            "^(feat|fix|perf|refactor|docs|test|build|ci|style|chore)(?:\\(([^)]*)\\))?!?:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE);
    /** 发布内容最多展示的条目总数，超出部分折叠为数量说明。 */
    private static final int MAX_TOTAL_ITEMS = 10;
    /** 同一类型最多展示的条目数，避免单类刷屏。 */
    private static final int MAX_ITEMS_PER_TYPE = 4;
    /** 发布内容兜底条目数，用于全部提交都不带约定前缀的场景。 */
    private static final int FALLBACK_ITEM_COUNT = 3;
    /** 与发布申请字段长度保持一致。 */
    private static final int MAX_FIELD_LENGTH = 1000;
    /** 空白字符归一化，兼容全角空格与不换行空格。 */
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00a0\\u3000]+");

    @Override
    public ReleaseNoteDraft generate(ReleaseNoteContext context) {
        GitCommitRange range = context.commitRange();
        // 没有新提交时三个字段全部留空：无论是「发布后确认」还是回滚步骤都只是固定话术，
        // 预填进输入框反而要用户先清空再写，不如交给输入框的占位提示。
        if (range == null || range.isEmpty()) {
            return new ReleaseNoteDraft("", "", "", "RULE");
        }
        return new ReleaseNoteDraft(buildContent(range), buildDescription(context, range), buildRollback(range),
                "RULE");
    }

    /** 按提交类型聚合发布内容，输出固定编号列表。 */
    private String buildContent(GitCommitRange range) {
        // 没有新提交时正文留空，只把提示放进 warning，避免把「请手工补充」当成发布内容存进申请。
        if (range == null || range.isEmpty()) {
            return "";
        }
        Map<String, List<String>> sections = new LinkedHashMap<>();
        sections.put("新增功能", new ArrayList<>());
        sections.put("问题修复", new ArrayList<>());
        sections.put("性能优化", new ArrayList<>());
        sections.put("代码重构", new ArrayList<>());
        sections.put("构建调整", new ArrayList<>());
        List<String> others = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (GitCommitRange.Commit commit : range.commits()) {
            String message = normalizeMessage(commit.message());
            if (message.isBlank() || !seen.add(message)) continue;
            // 合并提交只用于判断范围内确有变更，不进入发布内容。
            if (message.startsWith("Merge ")) continue;
            Matcher matcher = CONVENTIONAL_COMMIT.matcher(message);
            if (!matcher.matches()) {
                others.add(message);
                continue;
            }
            String type = matcher.group(1).toLowerCase(Locale.ROOT);
            String scope = matcher.group(2);
            String subject = matcher.group(3).trim();
            String item = scope == null || scope.isBlank() ? subject : subject + "（" + scope.trim() + "）";
            switch (type) {
                case "feat" -> sections.get("新增功能").add(item);
                case "fix" -> sections.get("问题修复").add(item);
                case "perf" -> sections.get("性能优化").add(item);
                case "refactor" -> sections.get("代码重构").add(item);
                case "build", "ci" -> sections.get("构建调整").add(item);
                // docs、test、style、chore 属于内部整理，不进入发布内容，避免噪音。
                default -> {
                }
            }
        }
        StringBuilder builder = new StringBuilder();
        int index = 1;
        for (Map.Entry<String, List<String>> section : sections.entrySet()) {
            List<String> items = section.getValue();
            if (items.isEmpty()) continue;
            int shown = Math.min(items.size(), MAX_ITEMS_PER_TYPE);
            for (int i = 0; i < shown && index <= MAX_TOTAL_ITEMS; i++) {
                builder.append(index++).append(". ").append(section.getKey()).append("：").append(items.get(i))
                        .append('\n');
            }
            if (items.size() > shown && index <= MAX_TOTAL_ITEMS) {
                builder.append(index++).append(". ").append(section.getKey()).append("：另有 ")
                        .append(items.size() - shown).append(" 项同类变更\n");
            }
        }
        if (builder.isEmpty()) {
            // 全部提交都是内部整理类前缀时，退回原始提交说明，保证发布内容不为空。
            for (int i = 0; i < others.size() && i < FALLBACK_ITEM_COUNT; i++) {
                builder.append(index++).append(". 其他变更：").append(others.get(i)).append('\n');
            }
            if (builder.isEmpty()) {
                for (int i = 0; i < range.commits().size() && i < FALLBACK_ITEM_COUNT; i++) {
                    String message = normalizeMessage(range.commits().get(i).message());
                    if (message.isBlank()) continue;
                    builder.append(index++).append(". 其他变更：").append(message).append('\n');
                }
            }
        } else if (!others.isEmpty()) {
            int shown = Math.min(others.size(), MAX_ITEMS_PER_TYPE);
            for (int i = 0; i < shown && index <= MAX_TOTAL_ITEMS; i++) {
                builder.append(index++).append(". 其他变更：").append(others.get(i)).append('\n');
            }
            if (others.size() > shown && index <= MAX_TOTAL_ITEMS) {
                builder.append(index++).append(". 其他变更：另有 ").append(others.size() - shown).append(" 项\n");
            }
        }
        String content = builder.toString().trim();
        // 有提交但都提不出可读内容（全是合并提交或空说明）时同样留空，由编排层补充提示。
        return content.isBlank() ? "" : limit(content);
    }

    /** 依据变更文件画像补充发布注意事项，避免让用户凭空回忆影响范围。 */
    private String buildDescription(ReleaseNoteContext context, GitCommitRange range) {
        Set<String> files = range == null || range.changedFiles() == null ? Set.of() : range.changedFiles();
        List<String> notes = new ArrayList<>();
        if (hasSuffix(files, ".sql")) {
            notes.add("本次变更包含数据库脚本，发布前请确认脚本已在目标环境执行或已随包提供");
        }
        if (hasSuffix(files, ".yml", ".yaml", ".properties", ".conf", ".env")) {
            notes.add("本次变更涉及配置文件，发布后请核对配置项与环境变量是否生效");
        }
        if (hasFileName(files, "pom.xml", "build.gradle", "build.gradle.kts", "package.json", "package-lock.json",
                "pnpm-lock.yaml")) {
            notes.add("本次变更涉及依赖或构建配置，建议发布后先确认服务正常启动");
        }
        if (hasSuffix(files, ".vue", ".ts", ".js", ".css", ".scss", ".less")) {
            notes.add("本次变更包含前端资源，发布后请清理浏览器缓存后验证页面");
        }
        if (context.hostCount() > 1) {
            notes.add("本次发布覆盖 " + context.hostCount() + " 台主机，任一主机失败将整体标记为失败，请确认各主机网络与磁盘空间充足");
        }
        // 提交范围为估算值时提醒人工核对；没有新提交时无内容可核对，这句提示只是噪音。
        if (range != null && !range.isEmpty() && range.warning() != null) {
            notes.add("提交范围为估算值，请人工核对发布内容是否完整");
        }
        notes.add("发布后请确认服务启动日志与健康检查结果");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < notes.size(); i++) {
            builder.append(i + 1).append(". ").append(notes.get(i)).append('\n');
        }
        return limit(builder.toString().trim());
    }

    /** 生成通用回滚步骤，包含数据库脚本时补充回退脚本说明。 */
    private String buildRollback(GitCommitRange range) {
        List<String> steps = new ArrayList<>();
        steps.add("在发布记录中选择上一个成功版本执行回滚");
        steps.add("回滚完成后确认服务启动日志与健康检查结果");
        if (range != null && hasSuffix(range.changedFiles(), ".sql")) {
            steps.add("本次包含数据库脚本变更，需按脚本说明执行对应的回退脚本");
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            builder.append(i + 1).append(". ").append(steps.get(i)).append('\n');
        }
        return limit(builder.toString().trim());
    }

    /** 判断文件集合中是否存在指定后缀的文件。 */
    private boolean hasSuffix(Set<String> files, String... suffixes) {
        for (String file : files) {
            if (file == null) continue;
            String lower = file.toLowerCase(Locale.ROOT);
            for (String suffix : suffixes) {
                if (lower.endsWith(suffix)) return true;
            }
        }
        return false;
    }

    /** 判断文件集合中是否存在指定文件名的文件，忽略目录层级。 */
    private boolean hasFileName(Set<String> files, String... names) {
        for (String file : files) {
            if (file == null) continue;
            String lower = file.toLowerCase(Locale.ROOT);
            int slash = lower.lastIndexOf('/');
            String name = slash >= 0 ? lower.substring(slash + 1) : lower;
            for (String candidate : names) {
                if (name.equals(candidate)) return true;
            }
        }
        return false;
    }

    /** 压缩空白并去除首尾空格，避免提交说明中的换行破坏列表结构。 */
    private String normalizeMessage(String message) {
        if (message == null) return "";
        return WHITESPACE.matcher(message).replaceAll(" ").trim();
    }

    /** 按字段长度上限截断，保持与发布申请保存校验一致。 */
    private String limit(String text) {
        if (text == null) return "";
        return text.length() <= MAX_FIELD_LENGTH ? text : text.substring(0, MAX_FIELD_LENGTH).trim();
    }
}
