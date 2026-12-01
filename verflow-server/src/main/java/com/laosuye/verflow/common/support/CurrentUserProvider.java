package com.laosuye.verflow.common.support;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import com.laosuye.verflow.config.AuthenticatedUser;

/**
 * 获取当前操作用户主键，为公共审计字段自动填充提供统一入口。
 *
 * @author laosuye
 */
@Component
public class CurrentUserProvider {

    /** 无登录上下文的系统任务使用的操作人标识。 */
    private static final Long SYSTEM_USER_ID = 0L;

    /**
     * 从 Spring Security 上下文读取经 JWT 校验的用户。
     * 后台线程、初始化数据等无用户上下文场景统一使用系统用户。
     *
     * @return 当前操作用户主键
     */
    public Long getCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        return SYSTEM_USER_ID;
    }
}
