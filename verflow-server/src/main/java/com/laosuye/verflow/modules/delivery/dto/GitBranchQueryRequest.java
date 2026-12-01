package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 查询远程 Git 分支请求，仅接收仓库地址和已保存凭证引用。
 *
 * @param repositoryUrl Git 仓库地址
 * @param gitCredentialId 可选 Git 凭证主键
 * @author laosuye
 */
public record GitBranchQueryRequest(
        @NotBlank(message = "Git仓库地址不能为空")
        @Size(max = 512, message = "Git仓库地址不能超过512个字符")
        String repositoryUrl,
        Long gitCredentialId) {
}
