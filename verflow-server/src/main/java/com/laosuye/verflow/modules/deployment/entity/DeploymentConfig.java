package com.laosuye.verflow.modules.deployment.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 应用发布配置实体，只描述受控发布规则，不包含任意远程命令。
 *
 * @author laosuye
 */
@Data
@TableName("deployment_config")
public class DeploymentConfig extends BaseModel {

    /** 发布配置名称。 */
    @TableField("config_name")
    private String configName;
    /** 所属应用主键。 */
    @TableField("application_id")
    private Long applicationId;
    /** 目标环境主键。 */
    @TableField("environment_id")
    private Long environmentId;
    /** 目标主机组主键。 */
    @TableField("host_group_id")
    private Long hostGroupId;
    /**
     * 关联数据库配置主键，仅 JAR/WAR 可选；ZIP 发布不关联数据库。
     * 更新策略设为 ALWAYS：页面清空关联后提交 null，必须落库为 NULL，
     * 否则 MyBatis-Plus 默认 NOT_NULL 策略会跳过该字段，导致旧关联残留。
     */
    @TableField(value = "database_config_id", updateStrategy = FieldStrategy.ALWAYS)
    private Long databaseConfigId;
    /** 发布方式：SERIAL 或 PARALLEL。 */
    @TableField("deployment_mode")
    private String deploymentMode;
    /** 最大并行主机数。 */
    @TableField("max_parallelism")
    private Integer maxParallelism;
    /** 是否需要备份：1-备份当前版本，0-不备份并清理历史备份与临时目录。 */
    @TableField("backup_enabled")
    private Integer backupEnabled;
    /** 配置状态：1-启用，0-停用。 */
    @TableField("status")
    private Integer status;
    /**
     * 配置备注。
     * 更新策略设为 ALWAYS：页面清空备注后提交 null，必须落库为 NULL，避免旧备注残留。
     */
    @TableField(value = "remark", updateStrategy = FieldStrategy.ALWAYS)
    private String remark;
    /** 启动脚本维护方式：0-手工维护，1-平台生成并在每次发布时覆盖。 */
    @TableField("script_mode")
    private Integer scriptMode;
    /** 平台生成脚本的参数快照（JSON），手工维护模式下为空。 */
    @TableField(value = "script_config_json", updateStrategy = FieldStrategy.ALWAYS)
    private String scriptConfigJson;
    /** 最近一次渲染的 start.sh（内含先停后启），仅用于页面回显。 */
    @TableField(value = "start_script_content", updateStrategy = FieldStrategy.ALWAYS)
    private String startScriptContent;
    /** 历史 stop.sh 内容，单脚本模式下恒为 null；字段保留仅为兼容历史快照与旧数据。 */
    @TableField(value = "stop_script_content", updateStrategy = FieldStrategy.ALWAYS)
    private String stopScriptContent;
}
