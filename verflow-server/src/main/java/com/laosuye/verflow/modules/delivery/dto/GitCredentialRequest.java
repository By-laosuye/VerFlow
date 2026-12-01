package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Git 凭证新增或修改请求，敏感内容仅在请求处理期短暂存在。
 *
 * @param credentialName 凭证名称
 * @param credentialType 凭证类型
 * @param loginName Git 登录用户名
 * @param secret 密码或私钥，修改时为空表示保留原值
 * @param status 凭证状态
 * @param remark 凭证备注
 * @author laosuye
 */
public record GitCredentialRequest(
        @NotBlank(message = "Git凭证名称不能为空")
        @Size(max = 64, message = "Git凭证名称不能超过64个字符")
        String credentialName,
        @NotBlank(message = "Git凭证类型不能为空")
        @Pattern(regexp = "^(USERNAME_PASSWORD|SSH_PRIVATE_KEY)$", message = "Git凭证类型仅支持用户名密码或SSH_PRIVATE_KEY")
        String credentialType,
        @NotBlank(message = "Git登录用户名不能为空")
        @Size(max = 128, message = "Git登录名不能超过128个字符")
        String loginName,
        @Size(max = 16000, message = "Git凭证内容不能超过16000个字符")
        String secret,
        @Min(value = 0, message = "Git凭证状态只能为0或1")
        @Max(value = 1, message = "Git凭证状态只能为0或1")
        Integer status,
        @Size(max = 500, message = "Git凭证备注不能超过500个字符")
        String remark) {
}
