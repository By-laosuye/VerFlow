package com.laosuye.verflow.modules.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import com.laosuye.verflow.common.model.BaseModel;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 系统用户实体。密码字段只保存 BCrypt 哈希，禁止保存或返回明文。
 *
 * @author laosuye
 */
@TableName("sys_user")
@Data
public class SysUser extends BaseModel {

    /** 系统内唯一的登录账号。 */
    @TableField("username")
    private String username;

    /** BCrypt 密码哈希，禁止返回给前端。 */
    @TableField("password_hash")
    private String passwordHash;

    /** 页面展示用名称。 */
    @TableField("display_name")
    private String displayName;

    /** 角色编码，当前仅用于识别管理员（ADMIN），供消息中心兜底接收人使用。 */
    @TableField("role_code")
    private String roleCode;

    /** 账号状态：1-启用，0-禁用。 */
    @TableField("status")
    private Integer status;

    /** 最近一次密码校验成功的时间。 */
    @TableField("last_login_at")
    private LocalDateTime lastLoginAt;
}
