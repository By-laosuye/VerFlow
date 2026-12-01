package com.laosuye.verflow.modules.build.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 打包任务列表与详情响应。 @author laosuye */
public record BuildTaskResponse(Long id, String taskNo, Long buildConfigId, String configName, Long applicationId,
        String applicationName, Long environmentId, String environmentName, String branchName, String commitId,
        String commitMessage, String status, String failureReason, LocalDateTime createTime, LocalDateTime startTime,
        LocalDateTime endTime, Integer durationSeconds, List<BuildArtifactResponse> artifacts, String operatorName) { }
