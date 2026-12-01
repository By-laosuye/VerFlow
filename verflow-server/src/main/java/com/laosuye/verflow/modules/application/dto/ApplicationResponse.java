package com.laosuye.verflow.modules.application.dto;

/**
 * 应用列表与详情返回数据。
 *
 * @param id 主键
 * @param applicationCode 应用编码
 * @param applicationName 应用名称
 * @param applicationType 应用类型
 * @param repositoryUrl 应用默认 Git 仓库地址
 * @param artifactSourcePath 应用默认构建产物路径
 * @param artifactNameRule 应用默认包文件名
 * @param remark 应用备注
 * @author laosuye
 */
public record ApplicationResponse(
        Long id,
        String applicationCode,
        String applicationName,
        String applicationType,
        String repositoryUrl,
        String artifactSourcePath,
        String artifactNameRule,
        String remark) {
}
