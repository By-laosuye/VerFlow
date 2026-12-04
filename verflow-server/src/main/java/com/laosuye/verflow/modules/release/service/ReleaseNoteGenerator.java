package com.laosuye.verflow.modules.release.service;

/**
 * 发布说明生成器。
 * 规则实现始终可用，AI 实现是可选增强；编排层按全局开关选择，失败时回退到规则实现。
 *
 * @author laosuye
 */
public interface ReleaseNoteGenerator {

    /**
     * 根据提交范围生成发布说明草稿。
     *
     * @param context 生成上下文
     * @return 三个说明字段的草稿
     */
    ReleaseNoteDraft generate(ReleaseNoteContext context);
}
