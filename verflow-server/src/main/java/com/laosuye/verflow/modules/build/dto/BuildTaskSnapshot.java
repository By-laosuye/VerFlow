package com.laosuye.verflow.modules.build.dto;

import java.util.List;

/**
 * 持久化到任务的脱敏执行快照，防止配置修改影响历史任务。
 * jdkHome 记录创建任务时解析出的生效构建 JDK，为空表示沿用服务进程自身的 JAVA_HOME。
 *
 * @author laosuye
 */
public record BuildTaskSnapshot(String configName, String buildTool, String jdkHome, String artifactSourcePath,
        String artifactPackagingMode, String artifactNameRule, Integer timeoutSeconds, String applicationCode,
        String applicationType, String environmentCode, List<BuildStepSnapshot> steps) { }
