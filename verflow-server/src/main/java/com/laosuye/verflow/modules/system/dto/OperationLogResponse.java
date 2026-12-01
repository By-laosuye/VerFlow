package com.laosuye.verflow.modules.system.dto;

import java.time.LocalDateTime;

/**
 * 操作日志列表项。不含 detail，避免列表接口返回大段文本。
 *
 * @author laosuye
 */
public record OperationLogResponse(
        Long id,
        LocalDateTime operationTime,
        Long operatorUserId,
        String operatorName,
        String module,
        String operationType,
        String operationDesc,
        String targetType,
        String targetId,
        String targetName,
        String status,
        Long durationMs,
        String ip) {
}
