package com.laosuye.verflow.modules.delivery.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * Git 仓库认证凭证实体，仅持久化加密后的密码或私钥。
 *
 * @author laosuye
 */
@Data
@TableName("git_credential")
public class GitCredential extends BaseModel {

    /** 凭证名称。 */
    @TableField("credential_name")
    private String credentialName;

    /** 凭证类型：USERNAME_PASSWORD 或 SSH_PRIVATE_KEY。 */
    @TableField("credential_type")
    private String credentialType;

    /** Git 登录用户名。 */
    @TableField("login_name")
    private String loginName;

    /** AES-GCM 加密后的密码或私钥，禁止返回前端。 */
    @TableField("encrypted_secret")
    private String encryptedSecret;

    /** 加密随机初始化向量，禁止返回前端。 */
    @TableField("secret_iv")
    private String secretIv;

    /** 凭证状态：1-启用，0-停用。 */
    @TableField("status")
    private Integer status;

    /** 凭证备注。 */
    @TableField("remark")
    private String remark;
}
