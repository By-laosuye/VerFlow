package com.laosuye.verflow.modules.system.dto;

import com.laosuye.verflow.modules.system.entity.SysOperationLog;

/**
 * 操作日志详情，含完整脱敏摘要、traceId、URI、失败原因等诊断字段。
 *
 * @author laosuye
 */
public record OperationLogDetailResponse(
        Long id,
        java.time.LocalDateTime operationTime,
        Long operatorUserId,
        String operatorName,
        String module,
        String operationType,
        String operationDesc,
        String targetType,
        String targetId,
        String targetName,
        String detail,
        String requestUri,
        String requestMethod,
        String ip,
        String traceId,
        String status,
        String errorMessage,
        Long durationMs) {

    /** 由实体转换为详情响应。 */
    public static OperationLogDetailResponse from(SysOperationLog log) {
        return new OperationLogDetailResponse(
                log.getId(), log.getOperationTime(), log.getOperatorUserId(), log.getOperatorName(),
                log.getModule(), log.getOperationType(), log.getOperationDesc(), log.getTargetType(),
                log.getTargetId(), log.getTargetName(), log.getDetail(), log.getRequestUri(),
                log.getRequestMethod(), log.getIp(), log.getTraceId(), log.getStatus(),
                log.getErrorMessage(), log.getDurationMs());
    }
}
