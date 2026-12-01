package com.laosuye.verflow.modules.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.laosuye.verflow.modules.system.entity.SysUser;

/**
 * 系统用户数据访问接口。
 * 当前登录仅使用简单单表操作，复用 MyBatis-Plus BaseMapper。
 *
 * @author laosuye
 */
public interface SysUserMapper extends BaseMapper<SysUser> {
}
