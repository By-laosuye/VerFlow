package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 应用构建配置新增或修改请求。
 *
 * @param configCode 构建配置编码
 * @param configName 构建配置名称
 * @param applicationId 所属应用主键
 * @param environmentId 关联环境主键
 * @param repositoryUrl 本构建配置使用的 Git 仓库地址
 * @param gitCredentialId 本构建配置使用的 Git 凭证主键
 * @param defaultBranch 本构建配置使用的 Git 分支
 * @param buildTool 构建工具
 * @param jdkHome 本构建配置使用的 JDK 安装目录，可为空；为空时继承全局构建 JDK
 * @param artifactSourcePath 构建产物来源路径
 * @param artifactPackagingMode 制品归档方式
 * @param artifactNameRule 制品名称规则
 * @param timeoutSeconds 整体构建超时秒数
 * @param status 构建配置状态
 * @param remark 构建配置备注
 * @param steps 有序受控构建步骤
 * @author laosuye
 */
public record BuildConfigRequest(
        @NotBlank(message = "构建配置编码不能为空")
        @Pattern(regexp = "^[a-z][a-z0-9-]{0,63}$", message = "构建配置编码仅支持小写字母、数字和连字符，且必须以字母开头")
        String configCode,
        @NotBlank(message = "构建配置名称不能为空")
        @Size(max = 128, message = "构建配置名称不能超过128个字符")
        String configName,
        @NotNull(message = "所属应用不能为空")
        Long applicationId,
        @NotNull(message = "关联环境不能为空")
        Long environmentId,
        @NotBlank(message = "Git仓库地址不能为空")
        @Size(max = 512, message = "Git仓库地址不能超过512个字符")
        String repositoryUrl,
        Long gitCredentialId,
        @NotBlank(message = "构建分支不能为空")
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$", message = "构建分支格式不合法")
        String defaultBranch,
        @NotBlank(message = "构建工具不能为空")
        @Pattern(regexp = "^(MAVEN|NPM|PNPM)$", message = "构建工具仅支持MAVEN、NPM或PNPM")
        String buildTool,
        @Size(max = 512, message = "构建 JDK 路径不能超过512个字符")
        String jdkHome,
        @NotBlank(message = "构建产物来源路径不能为空")
        @Size(max = 512, message = "构建产物来源路径不能超过512个字符")
        String artifactSourcePath,
        @NotBlank(message = "制品归档方式不能为空")
        @Pattern(regexp = "^(FILE|DIRECTORY_TO_ZIP)$", message = "制品归档方式仅支持FILE或DIRECTORY_TO_ZIP")
        String artifactPackagingMode,
        @NotBlank(message = "制品名称规则不能为空")
        @Size(max = 255, message = "制品名称规则不能超过255个字符")
        String artifactNameRule,
        @NotNull(message = "整体构建超时不能为空")
        @Min(value = 60, message = "整体构建超时不能少于60秒")
        @Max(value = 7200, message = "整体构建超时不能超过7200秒")
        Integer timeoutSeconds,
        @NotNull(message = "构建配置状态不能为空")
        @Min(value = 0, message = "构建配置状态只能为0或1")
        @Max(value = 1, message = "构建配置状态只能为0或1")
        Integer status,
        @Size(max = 500, message = "构建配置备注不能超过500个字符")
        String remark,
        @NotEmpty(message = "至少需要配置一个构建步骤")
        @Size(max = 10, message = "单个构建配置最多支持10个步骤")
        List<@Valid BuildConfigStepRequest> steps) {
}
