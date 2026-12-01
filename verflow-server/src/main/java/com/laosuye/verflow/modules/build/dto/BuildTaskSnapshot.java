package com.laosuye.verflow.modules.build.dto;

import java.util.List;

/** 持久化到任务的脱敏执行快照，防止配置修改影响历史任务。 @author laosuye */
public record BuildTaskSnapshot(String configName, String buildTool, String artifactSourcePath,
        String artifactPackagingMode, String artifactNameRule, Integer timeoutSeconds, String applicationCode,
        String applicationType, String environmentCode, List<BuildStepSnapshot> steps) { }
