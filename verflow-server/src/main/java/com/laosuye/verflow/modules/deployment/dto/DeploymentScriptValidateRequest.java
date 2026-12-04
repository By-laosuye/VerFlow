package com.laosuye.verflow.modules.deployment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 启动脚本校验请求：只做静态检查，不执行脚本、不连接主机。
 *
 * @param scriptContent 待校验的脚本内容
 * @author laosuye
 */
public record DeploymentScriptValidateRequest(
        @NotBlank(message = "脚本内容不能为空")
        @Size(max = 20000, message = "脚本内容不能超过20000个字符") String scriptContent) { }
