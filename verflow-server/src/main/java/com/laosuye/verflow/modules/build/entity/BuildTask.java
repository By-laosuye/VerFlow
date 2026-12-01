package com.laosuye.verflow.modules.build.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/** 打包任务实体，持久化创建时的脱敏配置快照和执行状态。 @author laosuye */
@Data
@TableName("build_task")
public class BuildTask extends BaseModel {
    /** 平台生成的可读任务号。 */
    @TableField("task_no") private String taskNo;
    /** 发起任务的构建配置主键。 */
    @TableField("build_config_id") private Long buildConfigId;
    /** 应用主键快照索引字段。 */
    @TableField("application_id") private Long applicationId;
    /** 环境主键快照索引字段。 */
    @TableField("environment_id") private Long environmentId;
    /** 应用名称快照。 */
    @TableField("application_name") private String applicationName;
    /** 环境名称快照。 */
    @TableField("environment_name") private String environmentName;
    /** 不包含凭据的仓库地址快照。 */
    @TableField("repository_url") private String repositoryUrl;
    /** Git 凭据主键快照，绝不存储明文。 */
    @TableField("git_credential_id") private Long gitCredentialId;
    /** 本次构建分支。 */
    @TableField("branch_name") private String branchName;
    /** 实际拉取的提交 SHA。 */
    @TableField("commit_id") private String commitId;
    /** 实际提交说明。 */
    @TableField("commit_message") private String commitMessage;
    /** 脱敏构建参数和步骤快照。 */
    @TableField("config_snapshot_json") private String configSnapshotJson;
    /** 六种统一任务状态。 */
    @TableField("status") private String status;
    /** 不含敏感信息的失败摘要。 */
    @TableField("failure_reason") private String failureReason;
    /** 相对构建根目录的工作目录。 */
    @TableField("workspace_path") private String workspacePath;
    /** 相对构建根目录的日志文件路径。 */
    @TableField("log_file_path") private String logFilePath;
    /** 实际开始时间。 */
    @TableField("start_time") private LocalDateTime startTime;
    /** 实际结束时间。 */
    @TableField("end_time") private LocalDateTime endTime;
    /** 实际执行秒数。 */
    @TableField("duration_seconds") private Integer durationSeconds;
}
