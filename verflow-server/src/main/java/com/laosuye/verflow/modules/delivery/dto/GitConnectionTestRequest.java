package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Git 连通性测试草稿请求，不要求已保存应用代码来源。
 *
 * @param repositoryUrl 当前表单中的 Git 仓库地址
 * @param gitCredentialId 可选的已保存 Git 凭证主键
 * @author laosuye
 */
public record GitConnectionTestRequest(
        @NotBlank(message = "Git仓库地址不能为空")
        @Size(max = 512, message = "Git仓库地址不能超过512个字符")
        String repositoryUrl,
        Long gitCredentialId) {
}
