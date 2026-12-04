package com.laosuye.verflow.modules.release.dto;

/**
 * 发布说明草稿，只用于回填表单，不随申请保存。
 * source 标明实际生效的生成方式，便于页面提示用户是否需要人工复核。
 *
 * @param content 发布内容
 * @param description 发布说明
 * @param rollbackDescription 回滚说明
 * @param source 生成方式：RULE 规则生成、AI 大模型生成
 * @param sourceLabel 生成方式展示文案
 * @param commitCount 参与生成的提交条数
 * @param baseCommitId 本次比较使用的基点提交，为空表示未找到上次发布记录
 * @param warning 范围退化或没有新提交时的提示，正常为空
 * @author laosuye
 */
public record ReleaseNoteDraftResponse(
        String content,
        String description,
        String rollbackDescription,
        String source,
        String sourceLabel,
        int commitCount,
        String baseCommitId,
        String warning) {
}
