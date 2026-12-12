package com.laosuye.verflow.modules.scheduler.service;

import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.service.MessageDispatcher;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.scheduler.enums.ScheduledTaskLogResult;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * 定时任务派发器。扫描到期任务后 CAS 领取,再投递到独立线程池按类型路由到处理器;
 * 扫描线程只投递不执行业务,避免长任务阻塞后续扫描。
 * 每次派发无论结果如何都写一条执行日志,日志记录失败只告警、不影响任务状态收敛。
 *
 * @author laosuye
 */
@Component
public class ScheduledTaskDispatcher {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScheduledTaskDispatcher.class);

    /** 单次扫描最多领取的任务数。 */
    @Value("${verflow.scheduler.batch-size:50}")
    private int batchSize;

    /** 定时任务业务服务。 */
    @Autowired
    private ScheduledTaskService scheduledTaskService;
    /** 业务模块注册的处理器列表,由 Spring 自动收集。 */
    @Autowired
    private List<ScheduledTaskHandler> handlers;
    /** 派发专用线程池。 */
    @Autowired
    @Qualifier("scheduledTaskExecutor")
    private ThreadPoolTaskExecutor scheduledTaskExecutor;
    /** 操作日志服务。 */
    @Autowired
    private OperationLogService operationLogService;
    /** 消息分发器,任务最终失败时通知创建人。 */
    @Autowired
    private MessageDispatcher messageDispatcher;
    /** 执行日志服务,统一记录每次触发的结果与关键耗时。 */
    @Autowired
    private ScheduledTaskLogService scheduledTaskLogService;

    /**
     * 扫描并派发到期任务。扫描频率由配置提供,默认 5 秒。
     */
    @Scheduled(fixedDelayString = "${verflow.scheduler.poll-interval-ms:5000}")
    public void poll() {
        List<ScheduledTask> dueTasks = scheduledTaskService.claimDueTasks(batchSize);
        for (ScheduledTask task : dueTasks) {
            scheduledTaskExecutor.execute(() -> dispatch(task));
        }
    }

    /**
     * 手动立即执行一次。复用到期扫描相同的领取、派发与状态收敛链路,
     * 保证执行日志、站内消息与结果回写行为完全一致。
     * 仅待排队任务可领取；领取失败说明任务正在执行或已不在可运行状态。
     */
    public void runOnce(Long id) {
        ScheduledTask task = scheduledTaskService.claimForManualRun(id);
        if (task == null) {
            throw new IllegalStateException("任务当前不可执行，请确认任务处于待排队状态");
        }
        // 与定时触发同样投递到独立线程池，避免长任务阻塞请求线程。
        scheduledTaskExecutor.execute(() -> dispatch(task));
    }

    /** 按任务类型找到处理器并执行,统一收敛结果、写执行日志与异常。 */
    private void dispatch(ScheduledTask task) {
        ScheduledTaskHandler handler = handlers.stream()
                .filter(item -> item.supports(task.getTaskType()))
                .findFirst()
                .orElse(null);
        if (handler == null) {
            LOGGER.error("定时任务类型未注册 scheduledTaskId={} taskNo={} taskType={}", task.getId(),
                    task.getTaskNo(), task.getTaskType());
            ScheduledTaskResult result = ScheduledTaskResult.failed("未注册的任务类型：" + task.getTaskType());
            scheduledTaskLogService.record(task, ScheduledTaskLogResult.UNREGISTERED, null,
                    result.failureReason(), 0L, null);
            scheduledTaskService.markTerminal(task.getId(), result, scheduledTaskService.writeResultJson(result));
            return;
        }

        long start = System.currentTimeMillis();
        try {
            ScheduledTaskResult result = handler.execute(task);
            long durationMs = System.currentTimeMillis() - start;
            String resultJson = scheduledTaskService.writeResultJson(result);
            String targetSummary = describeTarget(handler, task);
            ScheduledTaskLogResult logResult = resolveLogResult(result);

            switch (result.status()) {
                case SUCCESS -> {
                    scheduledTaskLogService.record(task, logResult, targetSummary, null, durationMs, resultJson);
                    scheduledTaskService.markSuccess(task.getId(), result.executionNo(), resultJson);
                    recordSystemLog(task, OperationType.EXECUTE, "定时任务触发成功", result.failureReason());
                    publishSuccessMessage(task, targetSummary, durationMs);
                }
                case WAITING -> {
                    scheduledTaskLogService.record(task, logResult, targetSummary, result.failureReason(), durationMs,
                            resultJson);
                    if (result.retryable()) {
                        ScheduledTaskService.RetryOutcome outcome = scheduledTaskService.markRetry(
                                task.getId(), result, resultJson);
                        // 每次可重试失败都通知：未到上限发「重试中」，达到上限发「已停止」终态消息。
                        publishRetryMessage(task, result, outcome, targetSummary, durationMs);
                    } else {
                        // 前置不满足跳过:不消耗重试,按 Cron 继续下一个触发点
                        scheduledTaskService.markSkipped(task.getId(), result, resultJson);
                        recordSystemLog(task, OperationType.SYSTEM, "定时任务前置不满足已跳过", result.failureReason());
                    }
                }
                case FAILED -> {
                    scheduledTaskLogService.record(task, logResult, targetSummary, result.failureReason(), durationMs,
                            resultJson);
                    scheduledTaskService.markTerminal(task.getId(), result, resultJson);
                    recordSystemLog(task, OperationType.SYSTEM, "定时任务执行失败", result.failureReason());
                    publishFailureMessage(task, result);
                }
                default -> {
                    LOGGER.error("定时任务返回未知状态 scheduledTaskId={} status={}", task.getId(),
                            result.status());
                    scheduledTaskLogService.record(task, ScheduledTaskLogResult.FAILED, targetSummary,
                            "未知状态：" + result.status(), durationMs, resultJson);
                    scheduledTaskService.markTerminal(task.getId(), result, resultJson);
                }
            }
            LOGGER.info("定时任务派发完成 scheduledTaskId={} taskNo={} result={} retryable={}", task.getId(),
                    task.getTaskNo(), result.status(), result.retryable());
        } catch (RuntimeException exception) {
            long durationMs = System.currentTimeMillis() - start;
            LOGGER.error("定时任务派发异常 scheduledTaskId={} taskNo={}", task.getId(), task.getTaskNo(), exception);
            ScheduledTaskResult result = ScheduledTaskResult.failed("调度执行异常：" + exception.getMessage());
            String resultJson = scheduledTaskService.writeResultJson(result);
            scheduledTaskLogService.record(task, ScheduledTaskLogResult.FAILED, describeTarget(handler, task),
                    result.failureReason(), durationMs, resultJson);
            scheduledTaskService.markTerminal(task.getId(), result, resultJson);
            recordSystemLog(task, OperationType.SYSTEM, "定时任务派发异常", result.failureReason());
            publishFailureMessage(task, result);
        }
    }

    /** 由调度结果推导执行日志结果编码,避免处理器重复声明日志类型。 */
    private ScheduledTaskLogResult resolveLogResult(ScheduledTaskResult result) {
        return switch (result.status()) {
            case SUCCESS -> ScheduledTaskLogResult.SUCCESS;
            case WAITING -> result.retryable() ? ScheduledTaskLogResult.RETRY : ScheduledTaskLogResult.SKIPPED;
            case FAILED -> ScheduledTaskLogResult.FAILED;
            default -> ScheduledTaskLogResult.FAILED;
        };
    }

    /** 读取执行对象摘要,查询失败时返回空,不影响任务收敛。 */
    private String describeTarget(ScheduledTaskHandler handler, ScheduledTask task) {
        try {
            return handler.describeTarget(task);
        } catch (RuntimeException exception) {
            LOGGER.warn("查询定时任务执行对象失败 scheduledTaskId={} message={}", task.getId(),
                    exception.getMessage());
            return null;
        }
    }

    /** 记录系统操作日志,失败不影响任务收敛。 */
    private void recordSystemLog(ScheduledTask task, OperationType type, String desc, String detail) {
        try {
            operationLogService.recordSystem("定时任务", type, desc, "ScheduledTask",
                    String.valueOf(task.getId()), task.getTaskNo(), detail);
        } catch (Exception exception) {
            LOGGER.warn("记录定时任务操作日志失败 scheduledTaskId={}", task.getId(), exception);
        }
    }

    /**
     * 可重试失败的每次回写都推送站内消息给任务创建人。
     * 未达上限发 SCHEDULE_RETRY（重试中，含第几次/共几次、退避间隔）；
     * 达到上限转失败终态时发 SCHEDULE_FAILED（已停止），每条用重试次数做幂等后缀，保证各次都留痕。
     * 接收人取任务创建人，与发布申请执行人无关。
     */
    private void publishRetryMessage(ScheduledTask task, ScheduledTaskResult result,
            ScheduledTaskService.RetryOutcome outcome, String targetSummary, long durationMs) {
        try {
            boolean terminal = outcome.terminal();
            MessageType type = terminal ? MessageType.SCHEDULE_FAILED : MessageType.SCHEDULE_RETRY;
            int maxRetry = task.getMaxRetry() == null ? 3 : task.getMaxRetry();
            StringBuilder summary = new StringBuilder();
            summary.append("第 ").append(outcome.retryCount()).append(" / ").append(maxRetry).append(" 次重试");
            if (!terminal) {
                summary.append("，将自动重试");
            } else {
                summary.append("，已达上限任务停止，不再自动执行");
            }
            if (result.failureReason() != null && !result.failureReason().isBlank()) {
                summary.append("；原因：").append(result.failureReason());
            }
            // lastExecuteTime 在领取时写入本次触发时刻，手动重试后重试次数会归零，
            // 因此把它也纳入幂等键，保证每个触发周期的每条重试/终态消息都能落下。
            String fireMark = task.getLastExecuteTime() != null
                    ? String.valueOf(task.getLastExecuteTime())
                    : String.valueOf(System.currentTimeMillis());
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(type)
                    .businessType(MessageBusinessType.SCHEDULED_TASK)
                    .dedupKey(type.getDedupPrefix() + ":" + task.getTaskNo()
                            + ":" + (terminal ? "FAILED" : "RETRY") + ":" + outcome.retryCount()
                            + ":" + fireMark)
                    .businessId(task.getId())
                    .businessNo(task.getTaskNo())
                    .creatorUserId(task.getCreateUserId())
                    .applicationName(targetSummary)
                    .durationSeconds((int) Math.max(0, durationMs / 1000))
                    .failureSummary(summary.toString())
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递定时任务重试消息异常 scheduledTaskId={}", task.getId(), exception);
        }
    }

    /**
     * 任务每次成功触发都推送站内消息给任务创建人。
     * 周期任务会反复进入成功分支，幂等键带上本次触发时刻保证每次执行都产生一条消息，
     * 而不是像失败那样一个任务只通知一次；接收人取任务创建人，与发布申请执行人无关。
     */
    private void publishSuccessMessage(ScheduledTask task, String targetSummary, long durationMs) {
        try {
            // 周期任务每次成功都要留一条消息，用本次执行编号或当前时刻做幂等后缀，避免只落首条。
            String fireMark = task.getExecutionNo() != null && !task.getExecutionNo().isBlank()
                    ? task.getExecutionNo()
                    : String.valueOf(System.currentTimeMillis());
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(MessageType.SCHEDULE_SUCCESS)
                    .businessType(MessageBusinessType.SCHEDULED_TASK)
                    .dedupKey(MessageType.SCHEDULE_SUCCESS.getDedupPrefix() + ":" + task.getTaskNo()
                            + ":SUCCESS:" + fireMark)
                    .businessId(task.getId())
                    .businessNo(task.getTaskNo())
                    .creatorUserId(task.getCreateUserId())
                    .applicationName(targetSummary)
                    .durationSeconds((int) Math.max(0, durationMs / 1000))
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递定时任务成功消息异常 scheduledTaskId={}", task.getId(), exception);
        }
    }

    /** 任务进入失败终态时推送站内消息,复用消息中心的幂等键机制。 */
    private void publishFailureMessage(ScheduledTask task, ScheduledTaskResult result) {
        try {
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(MessageType.SCHEDULE_FAILED)
                    .businessType(MessageBusinessType.SCHEDULED_TASK)
                    .dedupKey(MessageType.SCHEDULE_FAILED.getDedupPrefix() + ":" + task.getTaskNo() + ":FAILED")
                    .businessId(task.getId())
                    .businessNo(task.getTaskNo())
                    .creatorUserId(task.getCreateUserId())
                    .failureSummary(result.failureReason())
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递定时任务失败消息异常 scheduledTaskId={}", task.getId(), exception);
        }
    }
}
