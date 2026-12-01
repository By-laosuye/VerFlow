package com.laosuye.verflow.modules.application.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 业务应用实体，维护后续打包和发布模块复用的应用基础信息。
 *
 * @author laosuye
 */
@Data
@TableName("application")
public class Application extends BaseModel {

    /** 应用编码，创建后不可修改。 */
    @TableField("application_code")
    private String applicationCode;

    /** 应用名称。 */
    @TableField("application_name")
    private String applicationName;

    /** 应用类型：ZIP、JAR、WAR。 */
    @TableField("application_type")
    private String applicationType;

    /** 应用默认 Git 仓库地址，供新增打包配置时回填。 */
    @TableField("repository_url")
    private String repositoryUrl;

    /** 应用默认构建产物路径，供新增打包配置时回填。 */
    @TableField("artifact_source_path")
    private String artifactSourcePath;

    /** 应用默认包文件名，供新增打包配置时回填。 */
    @TableField("artifact_name_rule")
    private String artifactNameRule;

    /** 应用备注。 */
    @TableField("remark")
    private String remark;
}
