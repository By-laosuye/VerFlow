package com.laosuye.verflow.modules.scheduler.service;

import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.scheduler.entity.ScheduledTask;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 定时任务启动恢复组件。服务重启后不再有派发线程,残留的执行中任务超过租约仍未回写结果,
 * 说明调度中断,重置为待排队等待下次扫描;与发布执行恢复的处理思路保持一致。
 *
 * @author laosuye
 */
@Component
public class ScheduledTaskRecovery implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(ScheduledTaskRecovery.class);

    /** 派发租约,派发动作本身很短,超过该时长视为进程中断。 */
    @Value("${verflow.scheduler.lease-minutes:5}")
    private long leaseMinutes;

    /** 定时任务业务服务。 */
    @Autowired
    private ScheduledTaskService scheduledTaskService;
    /** 操作日志服务,记录重启收敛动作。 */
    @Autowired
    private OperationLogService operationLogService;

    @Override
    public void run(ApplicationArguments args) {
        int recovered = scheduledTaskService.recoverStaleRunning(Duration.ofMinutes(leaseMinutes));
        if (recovered == 0) return;
        LOGGER.warn("服务重启后重新排队定时任务 count={}", recovered);
        try {
            operationLogService.recordSystem("定时任务", OperationType.SYSTEM, "重启恢复：残留定时任务重新排队",
                    "ScheduledTask", null, null, "重新排队数量=" + recovered);
        } catch (Exception exception) {
            LOGGER.warn("记录定时任务恢复日志失败 count={}", recovered, exception);
        }
    }
}
