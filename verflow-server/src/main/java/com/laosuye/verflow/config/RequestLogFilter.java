package com.laosuye.verflow.config;

import com.laosuye.verflow.common.support.ClientIpResolver;
import com.laosuye.verflow.common.support.LogTextSanitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 为每个 HTTP 请求建立追踪标识，并在请求完成时输出脱敏的访问日志。
 *
 * @author laosuye
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    /** 当前认证用户主键在请求属性中的键名。 */
    public static final String CURRENT_USER_ID_ATTRIBUTE = RequestLogFilter.class.getName() + ".currentUserId";
    /** 当前认证用户显示名在请求属性中的键名。 */
    public static final String CURRENT_USER_NAME_ATTRIBUTE = RequestLogFilter.class.getName() + ".currentUserName";

    private static final Logger LOGGER = LoggerFactory.getLogger(RequestLogFilter.class);
    private static final String TRACE_ID_HEADER = "X-Request-Id";
    private static final Pattern TRACE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9-]{8,64}$");
    /** 面板每 3 秒探活一次，成功响应不记访问日志，避免刷屏淹没业务请求。 */
    private static final String HEALTH_PATH = "/api/health";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String traceId = resolveTraceId(request.getHeader(TRACE_ID_HEADER));
        long startNanos = System.nanoTime();
        MDC.put("traceId", traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
            logRequestCompletion(request, response, durationMs);
            MDC.remove("traceId");
        }
    }

    /** 仅接受受控格式的上游追踪标识，避免日志注入。 */
    private String resolveTraceId(String requestTraceId) {
        if (requestTraceId != null && TRACE_ID_PATTERN.matcher(requestTraceId).matches()) {
            return requestTraceId;
        }
        return UUID.randomUUID().toString();
    }

    /**
     * 按响应状态输出访问摘要。不记录请求体、参数、请求头或认证凭据。
     * 面板健康探活的成功响应直接跳过；4xx/5xx 仍照常记录，便于排查故障。
     */
    private void logRequestCompletion(HttpServletRequest request, HttpServletResponse response, long durationMs) {
        int status = response.getStatus();
        if (status < HttpServletResponse.SC_BAD_REQUEST && isHealthProbe(request)) {
            return;
        }
        String user = describeUser(request);
        String ip = ClientIpResolver.resolve(request);
        if (status >= HttpServletResponse.SC_INTERNAL_SERVER_ERROR) {
            LOGGER.error("{} {} {} {}ms user={} ip={}",
                    request.getMethod(), request.getRequestURI(), statusWithText(status), durationMs, user, ip);
            return;
        }
        if (status >= HttpServletResponse.SC_BAD_REQUEST) {
            LOGGER.warn("{} {} {} {}ms user={} ip={}",
                    request.getMethod(), request.getRequestURI(), statusWithText(status), durationMs, user, ip);
            return;
        }
        LOGGER.info("{} {} {} {}ms user={} ip={}",
                request.getMethod(), request.getRequestURI(), statusWithText(status), durationMs, user, ip);
    }

    /** 面板探活路径判断：去掉 contextPath 后精确匹配 /api/health。 */
    private boolean isHealthProbe(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        String pathWithinApplication = contextPath != null && !contextPath.isEmpty()
                ? uri.substring(contextPath.length()) : uri;
        return HEALTH_PATH.equals(pathWithinApplication);
    }

    /**
     * 用户描述：优先显示登录名+主键（laosuye(1)），无登录态显示 -，
     * 只有主键没有名字时显示主键，避免 userId=null 这种无意义信息。
     */
    private String describeUser(HttpServletRequest request) {
        Object userId = request.getAttribute(CURRENT_USER_ID_ATTRIBUTE);
        if (userId == null) {
            return "-";
        }
        Object displayName = request.getAttribute(CURRENT_USER_NAME_ATTRIBUTE);
        if (displayName == null || String.valueOf(displayName).isBlank()) {
            return String.valueOf(userId);
        }
        return LogTextSanitizer.sanitize(String.valueOf(displayName).trim()) + "(" + userId + ")";
    }

    /** 状态码带文字，例如 200(OK)、404(Not Found)、500(Internal Server Error)。 */
    private String statusWithText(int status) {
        try {
            return status + "(" + HttpStatus.valueOf(status).getReasonPhrase() + ")";
        } catch (IllegalArgumentException exception) {
            return String.valueOf(status);
        }
    }
}
