package com.laosuye.verflow.modules.scheduler.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 定时任务执行日志。每次触发都落一条,记录任务类型、触发时间、执行对象、结果、失败原因与耗时。
 *
 * @author laosuye
 */
@Data
@TableName("scheduled_task_log")
public class ScheduledTaskLog extends BaseModel {

    /** 关联定时任务主键。 */
    @TableField("task_id")
    private Long taskId;

    /** 任务编号快照,任务删除后仍可追溯。 */
    @TableField("task_no")
    private String taskNo;

    /** 任务类型编码快照。 */
    @TableField("task_type")
    private String taskType;

    /** 实际开始执行时间。 */
    @TableField("trigger_time")
    private LocalDateTime triggerTime;

    /** 执行对象摘要,如应用/环境/分支或发布配置与保留份数。 */
    @TableField("target_summary")
    private String targetSummary;

    /** 执行结果编码,见 ScheduledTaskLogResult。 */
    @TableField("result")
    private String result;

    /** 脱敏后的失败或跳过原因。 */
    @TableField("failure_reason")
    private String failureReason;

    /** 处理器执行耗时,单位毫秒,不含排队时间。 */
    @TableField("duration_ms")
    private Long durationMs;

    /** 结构化执行明细 JSON。 */
    @TableField("detail_json")
    private String detailJson;
}
