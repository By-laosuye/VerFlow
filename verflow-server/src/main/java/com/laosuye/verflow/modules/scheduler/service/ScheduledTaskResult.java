package com.laosuye.verflow.modules.scheduler.service;

import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskStatus;
import java.util.List;
import java.util.Map;

/**
 * 定时任务处理结果。字段一次定义到位,避免契约变更波及所有处理器。
 *
 * @param status 回写调度状态:SUCCESS 成功、WAITING 重试/跳过等待、FAILED 失败
 * @param retryable 是否按退避策略重试;status 为 WAITING 且该值为 false 表示本次跳过、按 Cron 继续下一周期
 * @param executionNo 关联的业务执行编号,如发布执行编号
 * @param failureReason 脱敏后的失败或跳过原因
 * @param pendingIds 批量任务中仍待处理的业务主键,重试时只处理这些记录
 * @param resultData 业务自定义结果摘要,写入 result_json 供详情页展示
 * @author laosuye
 */
public record ScheduledTaskResult(ScheduledTaskStatus status, boolean retryable, String executionNo,
        String failureReason, List<Long> pendingIds, Map<String, Object> resultData) {

    /** 触发成功,任务进入终态。 */
    public static ScheduledTaskResult success(String executionNo) {
        return success(executionNo, Map.of());
    }

    /** 触发成功并携带业务结果摘要。 */
    public static ScheduledTaskResult success(String executionNo, Map<String, Object> resultData) {
        return new ScheduledTaskResult(ScheduledTaskStatus.SUCCESS, false, executionNo, null, List.of(), resultData);
    }

    /** 无业务执行编号的触发成功,如定时删除,仅携带业务结果摘要。 */
    public static ScheduledTaskResult success(Map<String, Object> resultData) {
        return success(null, resultData);
    }

    /** 可重试失败,保持待排队并由调度器安排下次重试。 */
    public static ScheduledTaskResult retry(String reason) {
        return retryPending(reason, List.of());
    }

    /** 批量任务部分可重试失败,只重试未完成项。 */
    public static ScheduledTaskResult retryPending(String reason, List<Long> pendingIds) {
        return retryPending(reason, pendingIds, Map.of());
    }

    /** 可重试失败并携带业务结果摘要。 */
    public static ScheduledTaskResult retryPending(String reason, List<Long> pendingIds,
            Map<String, Object> resultData) {
        return new ScheduledTaskResult(ScheduledTaskStatus.WAITING, true, null, reason, pendingIds, resultData);
    }

    /**
     * 前置条件不满足,本次跳过。周期任务不进入终态,按 Cron 继续下一个触发点,不消耗重试次数。
     * Dispatcher 通过 status=WAITING 且 retryable=false 识别跳过,并写入 SKIPPED 执行日志。
     */
    public static ScheduledTaskResult skipped(String reason) {
        return skipped(reason, Map.of());
    }

    /** 前置条件不满足并携带业务结果摘要,本次跳过、继续下一周期。 */
    public static ScheduledTaskResult skipped(String reason, Map<String, Object> resultData) {
        return new ScheduledTaskResult(ScheduledTaskStatus.WAITING, false, null, reason, List.of(), resultData);
    }

    /** 不可重试失败,直接进入失败终态。 */
    public static ScheduledTaskResult failed(String reason) {
        return failed(reason, Map.of());
    }

    /** 不可重试失败并携带业务结果摘要。 */
    public static ScheduledTaskResult failed(String reason, Map<String, Object> resultData) {
        return new ScheduledTaskResult(ScheduledTaskStatus.FAILED, false, null, reason, List.of(), resultData);
    }
}
