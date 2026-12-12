package com.laosuye.verflow.modules.scheduler.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 定时任务实体,固化一次定时触发的定义、调度状态与执行结果。
 * 调度状态与业务状态分离:本实体的状态只描述触发动作是否完成,不跟踪业务终态。
 *
 * @author laosuye
 */
@Data
@TableName("scheduled_task")
public class ScheduledTask extends BaseModel {

    /** 任务编号,平台生成,全局唯一。 */
    @TableField("task_no")
    private String taskNo;

    /** 任务类型编码,由业务模块处理器声明,如 RELEASE_PUBLISH。 */
    @TableField("task_type")
    private String taskType;

    /** 任务标题,页面列表展示用。 */
    @TableField("title")
    private String title;

    /** 备注,描述定时任务用途。 */
    @TableField("remark")
    private String remark;

    /** 业务对象类型,如 RELEASE_APPLICATION;通用任务可为空。 */
    @TableField("biz_type")
    private String bizType;

    /** 业务对象主键,批量任务取第一个目标主键作为代表值。 */
    @TableField("biz_id")
    private Long bizId;

    /** 执行参数快照 JSON,创建时固化,不含凭证或密钥明文。 */
    @TableField("payload_json")
    private String payloadJson;

    /** 计划执行时间,历史单次任务字段;V3 周期任务不再写入,改用 nextFireTime。 */
    @TableField("scheduled_time")
    private LocalDateTime scheduledTime;

    /** Cron 时间表达式,Spring 6 位格式:秒 分 时 日 月 周。 */
    @TableField("cron_expression")
    private String cronExpression;

    /** 下次触发时间,由服务端根据 Cron 计算。 */
    @TableField("next_fire_time")
    private LocalDateTime nextFireTime;

    /** 最近一次实际触发时间。 */
    @TableField("last_fire_time")
    private LocalDateTime lastFireTime;

    /** 任务范围类型,如 DEPLOYMENT_CONFIG。 */
    @TableField("scope_type")
    private String scopeType;

    /** 任务范围主键,如发布配置主键。 */
    @TableField("scope_id")
    private Long scopeId;

    /** 调度状态,取值沿用平台统一任务状态。 */
    @TableField("status")
    private String status;

    /** 是否启用,停用后不参与到期扫描,启用后按原 Cron 继续。 */
    @TableField("enabled")
    private Boolean enabled;

    /** 已重试次数。 */
    @TableField("retry_count")
    private Integer retryCount;

    /** 最大重试次数。 */
    @TableField("max_retry")
    private Integer maxRetry;

    /** 下次重试时间,非空表示处于重试等待。 */
    @TableField("next_retry_time")
    private LocalDateTime nextRetryTime;

    /** 最近一次实际派发时间。 */
    @TableField("last_execute_time")
    private LocalDateTime lastExecuteTime;

    /** 任务进入终态的时间。 */
    @TableField("finish_time")
    private LocalDateTime finishTime;

    /** 关联的业务执行编号,如发布执行编号。 */
    @TableField("execution_no")
    private String executionNo;

    /** 执行结果摘要 JSON,批量场景逐条保存成功与失败明细。 */
    @TableField("result_json")
    private String resultJson;

    /** 最近一次失败的脱敏原因摘要。 */
    @TableField("last_error")
    private String lastError;

    /** 幂等键,全局唯一防重复创建。 */
    @TableField("idempotent_key")
    private String idempotentKey;
}
