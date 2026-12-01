package com.laosuye.verflow.modules.host.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.laosuye.verflow.common.model.BaseModel;
import lombok.Data;

/**
 * 目标主机实体。登录密码或私钥只保存加密内容，禁止直接返回给调用方。
 *
 * @author laosuye
 */
@Data
@TableName("host")
public class Host extends BaseModel {

    /** 主机名称。 */
    @TableField("host_name")
    private String hostName;

    /** 所属主机分组主键。 */
    @TableField("host_group_id")
    private Long hostGroupId;

    /** 主机 IP 地址或合法主机名。 */
    @TableField("host_address")
    private String hostAddress;

    /** SSH 端口。 */
    @TableField("ssh_port")
    private Integer sshPort;

    /** SSH 登录用户名。 */
    @TableField("login_user")
    private String loginUser;

    /** 登录方式：PASSWORD 或 PRIVATE_KEY。 */
    @TableField("login_type")
    private String loginType;

    /** AES-GCM 加密后的密码或私钥，不可返回前端。 */
    @TableField("encrypted_login_secret")
    private String encryptedLoginSecret;

    /** 加密随机初始化向量，不可返回前端。 */
    @TableField("login_secret_iv")
    private String loginSecretIv;

    /** 后续上传文件使用的目标主机临时目录。 */
    @TableField("temp_directory")
    private String tempDirectory;

    /** 主机备注。 */
    @TableField("remark")
    private String remark;

    /** 主机状态：1-启用，0-禁用。 */
    @TableField("status")
    private Integer status;
}
