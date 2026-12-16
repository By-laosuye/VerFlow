package com.laosuye.verflow.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 从 Authorization 请求头校验 JWT 和 Redis 登录会话，并建立 Spring Security 上下文。
 *
 * @author laosuye
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    /** JWT 验签服务。 */
    @Autowired
    private JwtTokenService jwtTokenService;

    /** Redis 登录会话服务。 */
    @Autowired
    private RedisLoginSessionService redisLoginSessionService;

    /** 未认证响应输出器。 */
    @Autowired
    private RestAuthenticationEntryPoint restAuthenticationEntryPoint;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String requestPath = request.getRequestURI().substring(request.getContextPath().length());
        return "/api/health".equals(requestPath) || "/api/auth/login".equals(requestPath);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || authorization.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        if (!authorization.startsWith(BEARER_PREFIX) || authorization.length() == BEARER_PREFIX.length()) {
            restAuthenticationEntryPoint.writeUnauthorized(response);
            return;
        }

        try {
            JwtTokenService.TokenClaims tokenClaims = jwtTokenService.parse(authorization.substring(BEARER_PREFIX.length()));
            if (!redisLoginSessionService.isSessionActive(tokenClaims.jti(), tokenClaims.userId())) {
                restAuthenticationEntryPoint.writeUnauthorized(response);
                return;
            }
            AuthenticatedUser currentUser = new AuthenticatedUser(
                    tokenClaims.userId(), tokenClaims.jti(), tokenClaims.displayName());
            request.setAttribute(RequestLogFilter.CURRENT_USER_ID_ATTRIBUTE, tokenClaims.userId());
            request.setAttribute(RequestLogFilter.CURRENT_USER_NAME_ATTRIBUTE, tokenClaims.displayName());
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    currentUser,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_LOGIN")));
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
            securityContext.setAuthentication(authentication);
            SecurityContextHolder.setContext(securityContext);
            filterChain.doFilter(request, response);
        } catch (DataAccessException exception) {
            // Redis 不可用不能被伪装成密码或 Token 错误，且日志不得记录请求头内容。
            LOGGER.error("Redis 登录会话校验失败 method={} path={}",
                    request.getMethod(), request.getRequestURI(), exception);
            writeServerError(response);
        } catch (io.jsonwebtoken.JwtException | IllegalArgumentException exception) {
            LOGGER.warn("JWT 认证失败 method={} path={} exceptionType={}",
                    request.getMethod(), request.getRequestURI(), exception.getClass().getSimpleName());
            restAuthenticationEntryPoint.writeUnauthorized(response);
        } catch (IllegalStateException exception) {
            LOGGER.error("JWT 认证配置或会话处理异常 method={} path={}",
                    request.getMethod(), request.getRequestURI(), exception);
            writeServerError(response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** Redis 或认证配置不可用时返回通用服务端错误，不泄露内部配置。 */
    private void writeServerError(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json");
        response.getWriter().write("{\"code\":500,\"message\":\"认证服务暂不可用，请稍后重试\",\"data\":null}");
    }
}
