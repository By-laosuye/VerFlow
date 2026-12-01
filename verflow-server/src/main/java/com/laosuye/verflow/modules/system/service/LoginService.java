package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.config.AuthenticatedUser;
import com.laosuye.verflow.config.JwtTokenService;
import com.laosuye.verflow.config.RedisLoginSessionService;
import com.laosuye.verflow.modules.system.dto.LoginResponse;
import com.laosuye.verflow.modules.system.entity.SysUser;
import com.laosuye.verflow.modules.system.mapper.SysUserMapper;
import jakarta.annotation.Resource;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 多账号密码登录服务。按用户名查询启用账号并校验 BCrypt 密码哈希，
 * 登录成功后签发 JWT 并创建 Redis 会话。不做角色区分，能登录即拥有全部功能。
 *
 * @author laosuye
 */
@Service
public class LoginService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LoginService.class);

    /** 系统用户单表数据访问对象。 */
    @Resource
    private SysUserMapper sysUserMapper;

    /** JWT 签发服务。 */
    @Autowired
    private JwtTokenService jwtTokenService;

    /** Redis 登录会话服务。 */
    @Autowired
    private RedisLoginSessionService redisLoginSessionService;

    /** BCrypt 校验器，仅比对哈希值，不保存明文密码。 */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 按用户名校验密码，校验成功后创建 Redis 会话并签发访问令牌。
     * 账号不存在、已禁用或密码错误统一返回 {@code null}，不向前端区分具体原因。
     *
     * @param username 登录账号
     * @param password 前端提交的登录密码
     * @return 登录成功返回令牌响应；校验失败返回 {@code null}
     */
    public LoginResponse login(String username, String password) {
        if (username == null || username.isBlank()) {
            return null;
        }
        SysUser user = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, username.trim()));
        if (user == null || user.getStatus() == null || user.getStatus() != 1
                || !passwordEncoder.matches(password, user.getPasswordHash())) {
            LOGGER.warn("登录失败 username={}", username.trim());
            return null;
        }
        JwtTokenService.IssuedToken issuedToken = jwtTokenService.issue(user.getId(), user.getDisplayName());
        updateLastLogin(user, issuedToken.jti());
        redisLoginSessionService.createSession(issuedToken.jti(), user.getId(), issuedToken.expiresAt());
        LOGGER.info("登录成功 userId={} username={}", user.getId(), user.getUsername());
        return new LoginResponse(issuedToken.accessToken(), issuedToken.expiresAt(), user.getId(), user.getDisplayName());
    }

    /**
     * 密码已校验成功但尚未经过 JWT 过滤器时，临时建立当前用户上下文以保持审计字段自动填充正确。
     *
     * @param user 已校验的登录用户
     * @param jti 本次登录生成的 JWT 会话标识
     */
    private void updateLastLogin(SysUser user, String jti) {
        SecurityContext originalContext = SecurityContextHolder.getContext();
        try {
            SecurityContext loginContext = SecurityContextHolder.createEmptyContext();
            loginContext.setAuthentication(new UsernamePasswordAuthenticationToken(
                    new AuthenticatedUser(user.getId(), jti, user.getDisplayName()), null));
            SecurityContextHolder.setContext(loginContext);

            // 使用实体更新而非 update(null, wrapper)，确保自动填充 updateTime 和 updateUserId。
            SysUser loginSuccessUser = new SysUser();
            loginSuccessUser.setId(user.getId());
            loginSuccessUser.setLastLoginAt(LocalDateTime.now());
            sysUserMapper.updateById(loginSuccessUser);
        } finally {
            SecurityContextHolder.setContext(originalContext);
        }
    }
}
