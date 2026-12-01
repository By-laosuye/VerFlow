package com.laosuye.verflow.modules.database.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 数据库脚本执行记录，保存每次执行的来源、结果和日志正文。
 *
 * @author laosuye
 */
@Data
@TableName("db_script_execution")
public class DbScriptExecution extends BaseModel {

    /** 脚本主键。 */
    @TableField("script_id")
    private Long scriptId;

    /** 执行时的数据库配置主键。 */
    @TableField("database_config_id")
    private Long databaseConfigId;

    /** 执行编号，手动执行为 MAN- 开头，发布触发时复用发布执行编号。 */
    @TableField("execution_no")
    private String executionNo;

    /** 触发方式：MANUAL、RELEASE。 */
    @TableField("trigger_type")
    private String triggerType;

    /** 发布触发时关联的发布申请主键。 */
    @TableField("release_application_id")
    private Long releaseApplicationId;

    /** 执行状态：执行中、成功、失败。 */
    @TableField("status")
    private String status;

    /** 开始时间。 */
    @TableField("started_time")
    private LocalDateTime startedTime;

    /** 结束时间。 */
    @TableField("end_time")
    private LocalDateTime endTime;

    /** 执行耗时，单位毫秒。 */
    @TableField("duration_ms")
    private Long durationMs;

    /** 执行人用户主键。 */
    @TableField("executed_by")
    private Long executedBy;

    /** 执行结果摘要。 */
    @TableField("result_message")
    private String resultMessage;

    /** 执行日志正文，执行结束后脱敏落库。 */
    @TableField("log_content")
    private String logContent;
}
