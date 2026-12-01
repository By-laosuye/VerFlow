package com.laosuye.verflow.modules.deployment.entity;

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
    /** 关联数据库配置主键，仅 JAR/WAR 可选；ZIP 发布不关联数据库。 */
    @TableField("database_config_id")
    private Long databaseConfigId;
    /** 发布方式：SERIAL 或 PARALLEL。 */
    @TableField("deployment_mode")
    private String deploymentMode;
    /** 最大并行主机数。 */
    @TableField("max_parallelism")
    private Integer maxParallelism;
    /** 配置状态：1-启用，0-停用。 */
    @TableField("status")
    private Integer status;
    /** 配置备注。 */
    @TableField("remark")
    private String remark;
}
