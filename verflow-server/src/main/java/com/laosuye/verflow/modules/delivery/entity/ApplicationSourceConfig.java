package com.laosuye.verflow.modules.delivery.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 应用 Git 代码来源配置实体。
 *
 * @author laosuye
 */
@Data
@TableName("application_source_config")
public class ApplicationSourceConfig extends BaseModel {

    /** 所属应用主键。 */
    @TableField("application_id")
    private Long applicationId;

    /** 受控协议的 Git 仓库地址。 */
    @TableField("repository_url")
    private String repositoryUrl;

    /** 可选 Git 凭证主键。 */
    @TableField("git_credential_id")
    private Long gitCredentialId;

    /** 默认 Git 分支。 */
    @TableField("default_branch")
    private String defaultBranch;

    /** 代码来源备注。 */
    @TableField("remark")
    private String remark;
}
