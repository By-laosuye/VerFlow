package com.laosuye.verflow.modules.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 应用新增或修改请求。
 *
 * @param applicationCode 应用编码，创建后不可修改
 * @param applicationName 应用名称
 * @param applicationType 应用类型
 * @param repositoryUrl 应用默认 Git 仓库地址
 * @param artifactSourcePath 应用默认构建产物路径
 * @param artifactNameRule 应用默认包文件名
 * @param remark 应用备注
 * @author laosuye
 */
public record ApplicationRequest(
        @NotBlank(message = "应用编码不能为空")
        @Pattern(regexp = "^[a-z][a-z0-9-]{0,63}$", message = "应用编码仅支持小写字母、数字和连字符，且必须以字母开头")
        String applicationCode,
        @NotBlank(message = "应用名称不能为空")
        @Size(max = 128, message = "应用名称不能超过128个字符")
        String applicationName,
        @NotBlank(message = "应用类型不能为空")
        @Pattern(regexp = "^(ZIP|JAR|WAR)$", message = "应用类型仅支持ZIP、JAR或WAR")
        String applicationType,
        @Size(max = 512, message = "Git仓库地址不能超过512个字符")
        String repositoryUrl,
        @Size(max = 512, message = "产物路径不能超过512个字符")
        String artifactSourcePath,
        @Size(max = 255, message = "包文件名不能超过255个字符")
        String artifactNameRule,
        @Size(max = 500, message = "应用备注不能超过500个字符")
        String remark) {
}
