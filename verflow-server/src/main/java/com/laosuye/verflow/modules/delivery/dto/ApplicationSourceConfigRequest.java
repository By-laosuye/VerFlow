package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 应用代码来源新增或修改请求。
 *
 * @param repositoryUrl Git 仓库地址
 * @param gitCredentialId 可选 Git 凭证主键
 * @param defaultBranch 默认分支
 * @param remark 代码来源备注
 * @author laosuye
 */
public record ApplicationSourceConfigRequest(
        @NotBlank(message = "Git仓库地址不能为空")
        @Size(max = 512, message = "Git仓库地址不能超过512个字符")
        String repositoryUrl,
        Long gitCredentialId,
        @NotBlank(message = "默认分支不能为空")
        @Size(max = 128, message = "默认分支不能超过128个字符")
        String defaultBranch,
        @Size(max = 500, message = "代码来源备注不能超过500个字符")
        String remark) {
}
