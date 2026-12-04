package com.laosuye.verflow.modules.delivery.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 应用受控构建配置实体，描述构建工具、产物规则和整体超时。
 *
 * @author laosuye
 */
@Data
@TableName("build_config")
public class BuildConfig extends BaseModel {

    /** 构建配置编码，创建后不可修改。 */
    @TableField("config_code")
    private String configCode;

    /** 构建配置名称。 */
    @TableField("config_name")
    private String configName;

    /** 所属应用主键。 */
    @TableField("application_id")
    private Long applicationId;

    /** 关联环境主键，同一应用同一环境仅允许一份配置。 */
    @TableField("environment_id")
    private Long environmentId;

    /** 本构建配置使用的 Git 仓库地址。 */
    @TableField("repository_url")
    private String repositoryUrl;

    /** 本构建配置使用的 Git 凭证主键，公开仓库可为空。 */
    @TableField("git_credential_id")
    private Long gitCredentialId;

    /** 本构建配置执行时使用的 Git 分支。 */
    @TableField("default_branch")
    private String defaultBranch;

    /** 构建工具：MAVEN、NPM、PNPM。 */
    @TableField("build_tool")
    private String buildTool;

    /**
     * 本构建配置使用的 JDK 安装目录绝对路径，留空继承全局构建 JDK。
     * 显式声明 ALWAYS 更新策略，保证用户清空该字段后能真正写回 NULL，而不是被默认策略忽略。
     */
    @TableField(value = "jdk_home", updateStrategy = FieldStrategy.ALWAYS)
    private String jdkHome;

    /** 相对 Git 工作目录的构建产物来源路径。 */
    @TableField("artifact_source_path")
    private String artifactSourcePath;

    /** 制品归档方式：FILE 或 DIRECTORY_TO_ZIP。 */
    @TableField("artifact_packaging_mode")
    private String artifactPackagingMode;

    /** 受限占位符组成的制品归档名称规则。 */
    @TableField("artifact_name_rule")
    private String artifactNameRule;

    /** 整体构建超时时间，单位秒。 */
    @TableField("timeout_seconds")
    private Integer timeoutSeconds;

    /** 构建配置状态：1-启用，0-停用。 */
    @TableField("status")
    private Integer status;

    /** 构建配置备注。 */
    @TableField("remark")
    private String remark;
}
