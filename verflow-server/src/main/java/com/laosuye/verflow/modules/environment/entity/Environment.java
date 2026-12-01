package com.laosuye.verflow.modules.environment.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 部署环境实体，维护可被后续应用和发布模块复用的环境基础信息。
 *
 * @author laosuye
 */
@Data
@TableName("environment")
public class Environment extends BaseModel {

    /** 环境编码，创建后不可修改。 */
    @TableField("environment_code")
    private String environmentCode;

    /** 环境名称。 */
    @TableField("environment_name")
    private String environmentName;

    /** 可选的 Spring Profile 启动参数。 */
    @TableField("spring_profile")
    private String springProfile;

    /** 环境状态：1-启用，0-禁用。 */
    @TableField("status")
    private Integer status;

    /** 环境说明。 */
    @TableField("description")
    private String description;
}
