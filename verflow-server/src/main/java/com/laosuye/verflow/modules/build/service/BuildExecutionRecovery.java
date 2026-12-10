package com.laosuye.verflow.modules.build.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 打包任务启动恢复组件。
 * 打包执行完全依赖内存中的线程池与子进程，服务一旦重启，残留记录就没有任何执行者，
 * 但页面仍显示「执行中」并把删除按钮拦住，因此启动时统一收敛为终态。
 * 只收敛状态与日志，不自动重跑：未知的主机与工作目录状态不适合隐式续跑。
 *
 * @author laosuye
 */
@Component
public class BuildExecutionRecovery implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(BuildExecutionRecovery.class);
    /** 执行中的任务在重启后不可能还有线程，统一标记为失败。 */
    private static final String RUNNING_REASON = "服务重启导致打包中断，请重新发起打包";
    /** 待排队任务从未开始执行，按取消收敛，与发布恢复对未开始主机的处理保持一致。 */
    private static final String WAITING_REASON = "服务重启时未开始执行";

    /** 打包任务数据访问对象。 */
    @Resource
    private BuildTaskMapper buildTaskMapper;
    /** 受控构建目录服务，用于按落库路径定位构建日志。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 构建日志服务，用于把中断原因补写进任务日志。 */
    @Autowired
    private BuildLogService buildLogService;
    /** 构建互斥与取消标记服务。 */
    @Autowired
    private BuildConcurrencyService buildConcurrencyService;

    /**
     * 启动时收敛残留打包记录。
     *
     * @param args 启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        List<BuildTask> unfinishedTasks = buildTaskMapper.selectList(Wrappers.<BuildTask>lambdaQuery()
                .in(BuildTask::getStatus, "待排队", "执行中"));
        if (unfinishedTasks.isEmpty()) return;
        LOGGER.warn("检测到服务重启前未结束的打包任务，开始收敛记录 count={}", unfinishedTasks.size());
        for (BuildTask task : unfinishedTasks) {
            try {
                recover(task);
            } catch (RuntimeException exception) {
                // 单条恢复失败不能阻断服务启动，但必须保留定位信息
                LOGGER.error("收敛残留打包任务失败 buildTaskId={} taskNo={}", task.getId(), task.getTaskNo(),
                        exception);
            }
        }
    }

    /** 将单条残留任务收敛为可解释的终态，并释放它占用的构建锁。 */
    private void recover(BuildTask task) {
        boolean running = "执行中".equals(task.getStatus());
        String reason = running ? RUNNING_REASON : WAITING_REASON;
        BuildTask update = new BuildTask();
        update.setId(task.getId());
        update.setStatus(running ? "失败" : "已取消");
        update.setFailureReason(reason);
        if (running) {
            // 只有执行中的任务才有真实耗时；待排队任务从未开始，结束时间留空更符合事实
            LocalDateTime endTime = LocalDateTime.now();
            update.setEndTime(endTime);
            update.setDurationSeconds(task.getStartTime() == null ? 0
                    : (int) Duration.between(task.getStartTime(), endTime).toSeconds());
        }
        buildTaskMapper.updateById(update);
        appendRecoveryLog(task, reason);
        releaseLockQuietly(task);
        LOGGER.warn("残留打包任务已收敛 buildTaskId={} taskNo={} status={}", task.getId(), task.getTaskNo(),
                update.getStatus());
    }

    /** 把中断原因补写进构建日志；日志不可写时不影响收敛结果。 */
    private void appendRecoveryLog(BuildTask task, String reason) {
        if (task.getLogFilePath() == null || task.getLogFilePath().isBlank()) return;
        try {
            Path logFile = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                    task.getLogFilePath());
            buildLogService.append(logFile, reason);
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("写入打包恢复日志失败 buildTaskId={}", task.getId(), exception);
        }
    }

    /** 释放构建锁与取消标记；Redis 不可用时锁按 TTL 自然过期，不影响收敛结果。 */
    private void releaseLockQuietly(BuildTask task) {
        try {
            buildConcurrencyService.release(task.getApplicationId(), task.getTaskNo());
        } catch (RuntimeException exception) {
            LOGGER.error("释放构建锁失败，锁将在 TTL 到期后自动释放 taskNo={}", task.getTaskNo(), exception);
        }
        try {
            buildConcurrencyService.clearCancel(task.getTaskNo());
        } catch (RuntimeException exception) {
            LOGGER.error("清理构建取消标记失败 taskNo={}", task.getTaskNo(), exception);
        }
    }
}
