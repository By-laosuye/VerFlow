package com.laosuye.verflow.modules.release.service;

/**
 * 发布说明生成结果。
 * 只描述三个说明字段与生成方式，提交范围提示由编排层补充。
 *
 * @param content 发布内容
 * @param description 发布说明
 * @param rollbackDescription 回滚说明
 * @param source 生成方式：RULE、AI
 * @author laosuye
 */
public record ReleaseNoteDraft(
        String content,
        String description,
        String rollbackDescription,
        String source) {
}
