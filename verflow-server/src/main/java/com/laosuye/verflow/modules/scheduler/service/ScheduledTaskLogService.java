package com.laosuye.verflow.modules.scheduler.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskLogResponse;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTaskLog;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskLogResult;
import com.laosuye.verflow.modules.scheduler.mapper.ScheduledTaskLogMapper;
import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 定时任务执行日志服务。每次触发统一写一条,日志失败不影响任务状态收敛。
 *
 * @author laosuye
 */
@Service
public class ScheduledTaskLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScheduledTaskLogService.class);
    /** 失败原因入库前截断长度,与数据库字段保持一致。 */
    private static final int MAX_ERROR_LENGTH = 1000;
    /** 执行对象摘要截断长度,与数据库字段保持一致。 */
    private static final int MAX_TARGET_LENGTH = 500;

    /** 执行日志数据访问对象。 */
    @Resource
    private ScheduledTaskLogMapper scheduledTaskLogMapper;

    /**
     * 记录一次执行结果。日志写入异常只记录告警,不向上抛出影响任务收敛。
     *
     * @param task 定时任务
     * @param result 执行结果编码
     * @param targetSummary 执行对象摘要,由业务处理器提供
     * @param failureReason 失败或跳过原因
     * @param durationMs 处理器执行耗时
     * @param detailJson 结构化执行明细
     */
    public void record(ScheduledTask task, ScheduledTaskLogResult result, String targetSummary,
            String failureReason, long durationMs, String detailJson) {
        try {
            ScheduledTaskLog log = new ScheduledTaskLog();
            log.setTaskId(task.getId());
            log.setTaskNo(task.getTaskNo());
            log.setTaskType(task.getTaskType());
            log.setTriggerTime(LocalDateTime.now());
            log.setTargetSummary(truncate(targetSummary, MAX_TARGET_LENGTH));
            log.setResult(result.getCode());
            log.setFailureReason(truncate(failureReason, MAX_ERROR_LENGTH));
            log.setDurationMs(Math.max(0L, durationMs));
            log.setDetailJson(detailJson);
            scheduledTaskLogMapper.insert(log);
        } catch (RuntimeException exception) {
            LOGGER.warn("定时任务执行日志写入失败 taskNo={} message={}", task.getTaskNo(), exception.getMessage());
        }
    }

    /**
     * 按任务分页查询执行日志,按触发时间倒序。
     *
     * @param taskId 定时任务主键
     * @param pageNo 页码
     * @param pageSize 每页数量
     * @return 分页响应
     */
    public PageResponse<ScheduledTaskLogResponse> page(Long taskId, long pageNo, long pageSize) {
        Page<ScheduledTaskLog> page = scheduledTaskLogMapper.selectPage(new Page<>(pageNo, pageSize),
                Wrappers.<ScheduledTaskLog>lambdaQuery()
                        .eq(ScheduledTaskLog::getTaskId, taskId)
                        .orderByDesc(ScheduledTaskLog::getTriggerTime)
                        .orderByDesc(ScheduledTaskLog::getId));
        List<ScheduledTaskLogResponse> records = page.getRecords().stream()
                .map(log -> new ScheduledTaskLogResponse(log.getId(), log.getTaskId(), log.getTaskNo(),
                        log.getTaskType(), log.getTriggerTime(), log.getTargetSummary(), log.getResult(),
                        ScheduledTaskLogResult.labelOf(log.getResult()), log.getFailureReason(),
                        log.getDurationMs(), log.getDetailJson()))
                .toList();
        return new PageResponse<>(records, page.getTotal(), page.getCurrent(), page.getSize());
    }

    /** 截断过长文案,避免超出数据库字段长度。 */
    private String truncate(String value, int maxLength) {
        if (value == null) return null;
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
