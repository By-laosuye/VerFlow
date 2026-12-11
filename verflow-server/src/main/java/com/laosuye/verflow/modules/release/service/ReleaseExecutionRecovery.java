package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.service.MessageDispatcher;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.entity.ReleaseApplicationHost;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationHostMapper;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import jakarta.annotation.Resource;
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
 * 发布执行启动恢复组件。
 * V1 为单实例部署,服务启动时不可能存在仍在执行的线程,因此把残留的“执行中”申请标记为失败,
 * 并写明可读原因;不自动续跑远端部署,避免在状态未知的主机上重复替换文件。
 *
 * @author laosuye
 */
@Component
public class ReleaseExecutionRecovery implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseExecutionRecovery.class);
    /** 恢复时写入的失败原因。 */
    private static final String RECOVERY_REASON = "服务重启导致发布中断，请重新发起发布申请";
    /** 恢复时未开始主机的状态说明。 */
    private static final String RECOVERY_HOST_REASON = "服务重启时未开始执行";

    /** 发布申请数据访问对象。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 发布申请主机快照数据访问对象。 */
    @Resource
    private ReleaseApplicationHostMapper releaseApplicationHostMapper;
    /** 发布日志服务。 */
    @Autowired
    private ReleaseLogService releaseLogService;
    /** 受控构建目录服务,用于按落库路径解析发布日志文件。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 发布互斥与取消标记服务。 */
    @Autowired
    private ReleaseConcurrencyService releaseConcurrencyService;
    /** 操作日志服务,记录服务重启导致的发布中断收敛。 */
    @Autowired
    private OperationLogService operationLogService;
    /** 消息分发器,任务中断收敛后推送站内消息。 */
    @Autowired
    private MessageDispatcher messageDispatcher;

    /**
     * 启动时收敛残留执行记录。
     *
     * @param args 启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        List<ReleaseApplication> running = releaseApplicationMapper.selectList(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getStatus, ReleaseStatus.RUNNING.getValue()));
        if (running.isEmpty()) return;
        LOGGER.warn("检测到服务重启前未结束的发布执行，开始收敛记录 count={}", running.size());
        for (ReleaseApplication application : running) {
            try {
                recover(application);
            } catch (RuntimeException exception) {
                // 单条恢复失败不能阻断服务启动,但必须保留定位信息
                LOGGER.error("收敛残留发布执行失败 releaseApplicationId={}", application.getId(), exception);
            }
        }
    }

    /** 将单条残留申请及其主机收敛为可解释的终态。 */
    private void recover(ReleaseApplication application) {
        List<ReleaseApplicationHost> hosts = releaseApplicationHostMapper.selectList(
                Wrappers.<ReleaseApplicationHost>lambdaQuery()
                        .eq(ReleaseApplicationHost::getReleaseApplicationId, application.getId()));
        for (ReleaseApplicationHost host : hosts) {
            ReleaseApplicationHost update = new ReleaseApplicationHost();
            update.setId(host.getId());
            if (ReleaseStatus.RUNNING.getValue().equals(host.getStatus())) {
                update.setStatus(ReleaseStatus.FAILED.getValue());
                update.setFailureReason(RECOVERY_REASON);
                update.setEndTime(LocalDateTime.now());
            } else if (ReleaseStatus.WAITING.getValue().equals(host.getStatus())) {
                update.setStatus(ReleaseStatus.CANCELLED.getValue());
                update.setFailureReason(RECOVERY_HOST_REASON);
            } else {
                continue;
            }
            releaseApplicationHostMapper.updateById(update);
        }
        ReleaseApplication update = new ReleaseApplication();
        update.setId(application.getId());
        update.setStatus(ReleaseStatus.FAILED.getValue());
        update.setFailureReason(RECOVERY_REASON);
        update.setEndTime(LocalDateTime.now());
        update.setDurationSeconds(application.getStartTime() == null ? 0
                : (int) Duration.between(application.getStartTime(), LocalDateTime.now()).toSeconds());
        releaseApplicationMapper.updateById(update);
        appendRecoveryLog(application);
        releaseConcurrencyService.release(application.getApplicationId(), application.getEnvironmentId(),
                application.getExecutionNo());
        releaseConcurrencyService.clearCancel(application.getExecutionNo());
        LOGGER.warn("残留发布执行已标记失败 releaseApplicationId={} executionNo={}", application.getId(),
                application.getExecutionNo());
        try {
            operationLogService.recordSystem("发布管理", OperationType.SYSTEM, "服务重启恢复：残留发布标记失败",
                    "ReleaseApplication", String.valueOf(application.getId()), application.getVersionNo(),
                    "执行编号=" + application.getExecutionNo() + "，原因=" + RECOVERY_REASON);
        } catch (Exception exception) {
            LOGGER.warn("记录发布恢复操作日志失败 releaseApplicationId={}", application.getId(), exception);
        }
        publishRecoveryMessage(application, hosts, update.getDurationSeconds());
    }

    /**
     * 投递任务中断收敛消息。这是最容易「事后才发现」的场景，因此即使收敛本身已经成功，
     * 也要主动告知记录创建人与管理员；幂等键带最终状态，多次重启重复收敛也只留一条。
     *
     * @param application 残留的发布申请
     * @param hosts 收敛前的主机快照，用于统计失败台数与定位首台中断主机
     * @param durationSeconds 从发起到收敛的时长，单位秒
     */
    private void publishRecoveryMessage(ReleaseApplication application, List<ReleaseApplicationHost> hosts,
            Integer durationSeconds) {
        try {
            Long failureHostId = hosts.stream()
                    .filter(host -> ReleaseStatus.RUNNING.getValue().equals(host.getStatus()))
                    .map(ReleaseApplicationHost::getHostId)
                    .findFirst()
                    .orElse(null);
            int failedCount = (int) hosts.stream()
                    .filter(host -> ReleaseStatus.RUNNING.getValue().equals(host.getStatus()))
                    .count();
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(MessageType.TASK_RECOVERED)
                    .dedupKey(MessageType.TASK_RECOVERED.getDedupPrefix() + ":" + application.getExecutionNo()
                            + ":" + ReleaseStatus.FAILED.getValue())
                    .businessId(application.getId())
                    .businessNo(application.getExecutionNo())
                    .creatorUserId(application.getCreateUserId())
                    .applicationId(application.getApplicationId())
                    .applicationName(application.getApplicationName())
                    .environmentName(application.getEnvironmentName())
                    .versionNo(application.getVersionNo())
                    .durationSeconds(durationSeconds)
                    .totalCount(hosts.size())
                    .failedCount(failedCount)
                    .failureHostId(failureHostId)
                    .failureSummary(RECOVERY_REASON)
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递发布恢复消息失败 releaseApplicationId={}", application.getId(), exception);
        }
    }

    /** 在执行日志中补充中断原因,日志不可写时不影响恢复结果。 */
    private void appendRecoveryLog(ReleaseApplication application) {
        if (application.getExecutionNo() == null) return;
        try {
            Path logFile = application.getLogFilePath() != null && !application.getLogFilePath().isBlank()
                    ? buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                            application.getLogFilePath())
                    : releaseLogService.resolveLogFile(ReleaseLogService.logKey(application.getVersionNo(),
                            application.getExecutionNo()));
            releaseLogService.append(logFile, null, null, RECOVERY_REASON);
        } catch (RuntimeException exception) {
            LOGGER.warn("写入发布恢复日志失败 releaseApplicationId={}", application.getId(), exception);
        }
    }
}
