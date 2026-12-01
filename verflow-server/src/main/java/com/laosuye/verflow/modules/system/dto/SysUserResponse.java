package com.laosuye.verflow.modules.system.dto;

import java.time.LocalDateTime;

/**
 * 系统用户列表响应，绝不返回密码哈希。
 *
 * @param id 用户主键
 * @param username 登录账号
 * @param displayName 用户名称
 * @param status 账号状态：1-启用，0-禁用
 * @param lastLoginAt 最近一次登录成功时间，未登录过为空
 * @param createTime 创建时间
 * @author laosuye
 */
public record SysUserResponse(Long id, String username, String displayName, Integer status,
        LocalDateTime lastLoginAt, LocalDateTime createTime) {
}
