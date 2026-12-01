package com.laosuye.verflow.modules.release.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 发布申请实体,固化一次发布所需的配置、主机范围、发布包和说明信息。
 * 申请保存后的快照不再与可变的发布配置联动,保证历史记录可追溯。
 *
 * @author laosuye
 */
@Data
@TableName("release_application")
public class ReleaseApplication extends BaseModel {

    /** 发布版本号,格式为 yyyyMMdd.VN,同一天内递增。 */
    @TableField("version_no")
    private String versionNo;
    /** 任务类型:DEPLOY 常规发布、ROLLBACK 回滚发布。 */
    @TableField("task_type")
    private String taskType;
    /** 回滚目标发布记录主键,普通发布为空。 */
    @TableField("rollback_from_id")
    private Long rollbackFromId;
    /** 回滚目标发布记录的版本号快照,普通发布为空。 */
    @TableField("rollback_from_version")
    private String rollbackFromVersion;
    /** 应用主键。 */
    @TableField("application_id")
    private Long applicationId;
    /** 应用名称快照。 */
    @TableField("application_name")
    private String applicationName;
    /** 应用类型快照:ZIP、JAR、WAR。 */
    @TableField("application_type")
    private String applicationType;
    /** 目标环境主键。 */
    @TableField("environment_id")
    private Long environmentId;
    /** 目标环境名称快照。 */
    @TableField("environment_name")
    private String environmentName;
    /** 原始发布配置主键,仅用于追溯。 */
    @TableField("deployment_config_id")
    private Long deploymentConfigId;
    /** 发布配置与受控参数快照,不含任何凭证或密钥明文。 */
    @TableField("deployment_config_snapshot_json")
    private String deploymentConfigSnapshotJson;
    /** 发布包来源:UPLOAD、BUILD_ARTIFACT、HISTORY、ONLINE_BUILD。 */
    @TableField("package_source_type")
    private String packageSourceType;
    /** 引用的构建产物主键,仅打包产物来源写入。 */
    @TableField("artifact_id")
    private Long artifactId;
    /** 在线打包使用的构建配置主键,仅在线打包来源写入。 */
    @TableField("build_config_id")
    private Long buildConfigId;
    /** 在线打包选择的 Git 分支,仅在线打包来源写入。 */
    @TableField("branch_name")
    private String branchName;
    /** 在线打包最近一次提交号快照。 */
    @TableField("commit_id")
    private String commitId;
    /** 在线打包最近一次提交说明快照。 */
    @TableField("commit_message")
    private String commitMessage;
    /** 在线打包最近一次提交作者快照。 */
    @TableField("commit_author")
    private String commitAuthor;
    /** 在线打包最近一次提交时间快照。 */
    @TableField("commit_time")
    private LocalDateTime commitTime;
    /** 发布包文件名快照,在线打包尚未生成产物时为空。 */
    @TableField("package_name")
    private String packageName;
    /** 相对受控制品根目录的发布包存储路径。 */
    @TableField("package_path")
    private String packagePath;
    /** 发布包字节大小。 */
    @TableField("package_size")
    private Long packageSize;
    /** 发布包 SHA-256 完整性校验值。 */
    @TableField("package_sha256")
    private String packageSha256;
    /** 统一任务状态取值,本期新建固定为待排队。 */
    @TableField("status")
    private String status;
    /** 发布执行编号,执行开始后生成。 */
    @TableField("execution_no")
    private String executionNo;
    /** 在线打包来源生成的构建任务主键。 */
    @TableField("build_task_id")
    private Long buildTaskId;
    /** 当前发布全局步骤编码。 */
    @TableField("current_step")
    private String currentStep;
    /** 发布实际开始执行时间。 */
    @TableField("start_time")
    private LocalDateTime startTime;
    /** 发布实际结束执行时间。 */
    @TableField("end_time")
    private LocalDateTime endTime;
    /** 发布执行耗时,单位秒。 */
    @TableField("duration_seconds")
    private Integer durationSeconds;
    /** 发布失败或超时的脱敏摘要。 */
    @TableField("failure_reason")
    private String failureReason;
    /** 相对发布任务受控根目录的日志文件路径。 */
    @TableField("log_file_path")
    private String logFilePath;
    /** 发布内容,描述本次功能、修复点或影响范围。 */
    @TableField("content")
    private String content;
    /** 发布说明,描述后续执行时的注意事项。 */
    @TableField("description")
    private String description;
    /** 回滚说明,记录回退包与人工操作步骤。 */
    @TableField("rollback_description")
    private String rollbackDescription;
}
