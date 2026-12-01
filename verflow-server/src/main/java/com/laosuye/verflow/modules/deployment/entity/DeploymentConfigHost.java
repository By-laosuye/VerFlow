package com.laosuye.verflow.modules.deployment.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/** 发布配置与目标主机的关联实体。 @author laosuye */
@Data
@TableName("deployment_config_host")
public class DeploymentConfigHost extends BaseModel {
    /** 所属发布配置主键。 */
    @TableField("deployment_config_id")
    private Long deploymentConfigId;
    /** 目标主机主键。 */
    @TableField("host_id")
    private Long hostId;
}
