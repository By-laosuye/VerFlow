package com.laosuye.verflow.modules.deployment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 脚本预览请求：只使用目录与脚本参数渲染，不校验主机与环境，也不写库。
 *
 * @param applicationType 应用类型：JAR 或 WAR，决定脚本形态
 * @param applicationName 应用名称，仅用于脚本头注释
 * @param serviceRoot 服务根目录绝对路径
 * @param deployDirectory 部署目录相对路径，留空表示服务根目录
 * @param logPath 日志路径，写进脚本由脚本自己重定向；留空使用默认值
 * @param environmentId 发布配置所属环境，用于把环境里配置的 Spring Profile 参数带入脚本
 * @param scriptConfig 脚本参数
 * @author laosuye
 */
public record DeploymentScriptPreviewRequest(
        @NotBlank(message = "应用类型不能为空") @Pattern(regexp = "^(JAR|WAR)$", message = "应用类型仅支持JAR或WAR") String applicationType,
        @Size(max = 128, message = "应用名称不能超过128个字符") String applicationName,
        @Size(max = 512, message = "服务根目录不能超过512个字符") String serviceRoot,
        @Size(max = 128, message = "部署目录不能超过128个字符") String deployDirectory,
        @Size(max = 512, message = "日志路径不能超过512个字符") String logPath,
        Long environmentId,
        @Valid DeploymentScriptConfig scriptConfig) { }
