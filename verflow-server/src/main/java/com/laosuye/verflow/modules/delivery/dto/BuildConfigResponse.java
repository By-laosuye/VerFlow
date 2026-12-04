package com.laosuye.verflow.modules.delivery.dto;

import java.util.List;

/**
 * 构建配置返回数据，包含有序受控构建步骤。
 *
 * @param id 主键
 * @param configCode 构建配置编码
 * @param configName 构建配置名称
 * @param applicationId 所属应用主键
 * @param environmentId 关联环境主键
 * @param repositoryUrl 本构建配置使用的 Git 仓库地址
 * @param gitCredentialId 本构建配置使用的 Git 凭证主键
 * @param defaultBranch 本构建配置使用的 Git 分支
 * @param buildTool 构建工具
 * @param jdkHome 本构建配置使用的 JDK 安装目录，为空表示继承全局构建 JDK
 * @param artifactSourcePath 构建产物来源路径
 * @param artifactPackagingMode 制品归档方式
 * @param artifactNameRule 制品名称规则
 * @param timeoutSeconds 整体构建超时秒数
 * @param status 构建配置状态
 * @param remark 构建配置备注
 * @param steps 有序构建步骤
 * @author laosuye
 */
public record BuildConfigResponse(
        Long id,
        String configCode,
        String configName,
        Long applicationId,
        Long environmentId,
        String repositoryUrl,
        Long gitCredentialId,
        String defaultBranch,
        String buildTool,
        String jdkHome,
        String artifactSourcePath,
        String artifactPackagingMode,
        String artifactNameRule,
        Integer timeoutSeconds,
        Integer status,
        String remark,
        List<BuildConfigStepResponse> steps) {
}
