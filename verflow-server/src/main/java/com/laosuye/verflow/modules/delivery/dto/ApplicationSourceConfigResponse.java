package com.laosuye.verflow.modules.delivery.dto;

/**
 * 应用代码来源返回数据，不包含 Git 凭证敏感内容。
 *
 * @param id 主键
 * @param applicationId 所属应用主键
 * @param repositoryUrl Git 仓库地址
 * @param gitCredentialId 可选 Git 凭证主键
 * @param defaultBranch 默认分支
 * @param remark 代码来源备注
 * @author laosuye
 */
public record ApplicationSourceConfigResponse(
        Long id,
        Long applicationId,
        String repositoryUrl,
        Long gitCredentialId,
        String defaultBranch,
        String remark) {
}
