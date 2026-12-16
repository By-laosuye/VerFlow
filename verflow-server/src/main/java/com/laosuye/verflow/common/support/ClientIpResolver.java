package com.laosuye.verflow.common.support;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 客户端 IP 解析：优先反向代理头，再取直连地址，统一清洗控制字符避免日志注入。
 * 访问日志与操作日志共用同一实现，保证 IP 口径一致。
 *
 * @author laosuye
 */
public final class ClientIpResolver {

    private ClientIpResolver() {
    }

    /**
     * 解析客户端 IP。
     *
     * @param request 当前请求，允许为 null（异步任务无请求上下文）
     * @return 清洗后的客户端 IP，取不到时返回 null
     */
    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return LogTextSanitizer.sanitize(forwarded.split(",")[0].trim());
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return LogTextSanitizer.sanitize(realIp.trim());
        }
        String remote = request.getRemoteAddr();
        return remote == null ? null : LogTextSanitizer.sanitize(remote);
    }
}
