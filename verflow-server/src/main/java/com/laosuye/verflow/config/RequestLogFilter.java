package com.laosuye.verflow.config;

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

    private static final Logger LOGGER = LoggerFactory.getLogger(RequestLogFilter.class);
    private static final String TRACE_ID_HEADER = "X-Request-Id";
    private static final Pattern TRACE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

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

    /** 按响应状态输出请求摘要，不记录请求体、参数、请求头或认证凭据。 */
    private void logRequestCompletion(HttpServletRequest request, HttpServletResponse response, long durationMs) {
        Object currentUserId = request.getAttribute(CURRENT_USER_ID_ATTRIBUTE);
        int status = response.getStatus();
        if (status >= HttpServletResponse.SC_INTERNAL_SERVER_ERROR) {
            LOGGER.error("请求完成 method={} path={} status={} durationMs={} userId={}",
                    request.getMethod(), request.getRequestURI(), status, durationMs, currentUserId);
            return;
        }
        if (status >= HttpServletResponse.SC_BAD_REQUEST) {
            LOGGER.warn("请求完成 method={} path={} status={} durationMs={} userId={}",
                    request.getMethod(), request.getRequestURI(), status, durationMs, currentUserId);
            return;
        }
        LOGGER.info("请求完成 method={} path={} status={} durationMs={} userId={}",
                request.getMethod(), request.getRequestURI(), status, durationMs, currentUserId);
    }
}
