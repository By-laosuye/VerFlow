package com.laosuye.verflow.config;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.common.support.OperationLogSanitizer;
import com.laosuye.verflow.modules.system.entity.SysOperationLog;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import com.laosuye.verflow.modules.system.service.SysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

/**
 * 操作日志切面。只拦截标注 {@link OperationLog} 的写接口，业务方法零侵入：
 * 前置采集操作人与请求上下文，环绕执行业务方法并计时，异常时记 FAIL 后原样抛出，
 * 最后用独立事务落库。日志写入失败只告警，绝不阻断业务。
 *
 * @author laosuye
 */
@Aspect
@Component
public class OperationLogAspect {

    private static final Logger LOGGER = LoggerFactory.getLogger(OperationLogAspect.class);

    /** 目标名称可从返回 DTO 的这些字段中自动提取，免去每个接口写 SpEL。 */
    private static final List<String> NAME_KEYS = List.of(
            "configName", "applicationName", "displayName", "releaseNo", "username",
            "name", "title", "hostName", "groupName", "databaseName");

    /** 不进入日志上下文的框架参数类型。 */
    private static final List<Class<?>> IGNORED_PARAMETER_TYPES = List.of(
            HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class,
            org.springframework.security.core.Authentication.class,
            org.springframework.validation.BindingResult.class,
            org.springframework.web.servlet.mvc.method.annotation.SseEmitter.class);

    @Autowired
    private CurrentUserProvider currentUserProvider;

    @Autowired
    private SysUserService sysUserService;

    @Autowired
    private OperationLogService operationLogService;

    @Resource
    private ObjectMapper objectMapper;

    private final SpelExpressionParser expressionParser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNameDiscoverer = new DefaultParameterNameDiscoverer();

    /** 环绕通知：拦截所有标注 @OperationLog 的方法。 */
    @Around("@annotation(operationLog)")
    public Object around(ProceedingJoinPoint joinPoint, OperationLog operationLog) throws Throwable {
        long startNanos = System.nanoTime();
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Object[] arguments = joinPoint.getArgs();

        RequestContext requestContext = captureRequestContext();
        Long userId = currentUserProvider.getCurrentUserId();
        String operatorName = sysUserService.resolveName(userId);
        String detail = operationLog.includeRequest() ? buildDetail(method, arguments) : null;

        Object result = null;
        String status = "SUCCESS";
        String errorMessage = null;
        try {
            result = joinPoint.proceed();
            // 登录失败等场景返回非 2xx 的 ResponseEntity 而不抛异常，需识别为 FAIL
            if (result instanceof ResponseEntity<?> response && !response.getStatusCode().is2xxSuccessful()) {
                status = "FAIL";
                errorMessage = OperationLogSanitizer.sanitizeError(
                        "HTTP " + response.getStatusCode().value());
            }
            return result;
        } catch (Throwable exception) {
            status = "FAIL";
            errorMessage = OperationLogSanitizer.sanitizeError(exception.getMessage());
            throw exception;
        } finally {
            try {
                StandardEvaluationContext context = buildEvaluationContext(method, arguments, result);
                String targetId = OperationLogSanitizer.truncate(
                        resolve(operationLog.targetId(), context), 128);
                String targetName = OperationLogSanitizer.truncate(
                        resolve(operationLog.targetName(), context), 255);
                if (targetName == null || targetName.isBlank()) {
                    targetName = extractTargetName(result);
                }
                // 登录时尚无登录上下文，用请求中的用户名作为操作人
                if (operationLog.type() == OperationType.LOGIN
                        && (userId == null || userId == 0L) && targetName != null) {
                    operatorName = targetName;
                }

                SysOperationLog log = new SysOperationLog();
                log.setOperationTime(LocalDateTime.now());
                log.setOperatorUserId(userId == null ? 0L : userId);
                log.setOperatorName(operatorName);
                log.setModule(operationLog.module());
                log.setOperationType(operationLog.type().name());
                log.setOperationDesc(operationLog.desc());
                log.setTargetType(blankToNull(operationLog.targetType()));
                log.setTargetId(blankToNull(targetId));
                log.setTargetName(blankToNull(targetName));
                log.setDetail(detail);
                log.setRequestUri(requestContext.uri());
                log.setRequestMethod(requestContext.method());
                log.setIp(requestContext.ip());
                log.setTraceId(requestContext.traceId());
                log.setStatus(status);
                log.setErrorMessage(errorMessage);
                log.setDurationMs((System.nanoTime() - startNanos) / 1_000_000L);
                operationLogService.record(log);
            } catch (Exception logException) {
                LOGGER.warn("操作日志写入失败 module={} desc={} error={}",
                        operationLog.module(), operationLog.desc(), logException.getMessage());
            }
        }
    }

    /** 采集 URI、HTTP 方法、IP 与 traceId；无请求上下文（异步任务）时返回空值。 */
    private RequestContext captureRequestContext() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return new RequestContext(null, null, null, MDC.get("traceId"));
        }
        HttpServletRequest request = servletAttributes.getRequest();
        return new RequestContext(
                OperationLogSanitizer.truncate(request.getRequestURI(), 255),
                OperationLogSanitizer.truncate(request.getMethod(), 8),
                OperationLogSanitizer.truncate(resolveIp(request), 64),
                MDC.get("traceId"));
    }

    /** 客户端 IP：优先反向代理头，再取直连地址，统一剥离控制字符。 */
    private String resolveIp(HttpServletRequest request) {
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

    /** 构建请求体摘要：路径参数、请求体与文件元信息，统一交给脱敏工具处理。 */
    private String buildDetail(Method method, Object[] arguments) {
        if (arguments == null || arguments.length == 0) {
            return null;
        }
        String[] parameterNames = parameterNameDiscoverer.getParameterNames(method);
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int index = 0; index < arguments.length; index++) {
            Object argument = arguments[index];
            if (argument == null || isIgnoredParameter(argument)) {
                continue;
            }
            String name = parameterNames != null && index < parameterNames.length
                    ? parameterNames[index] : "arg" + index;
            if (argument instanceof MultipartFile file) {
                payload.put(name, OperationLogSanitizer.summarizeFile(
                        file.getOriginalFilename(), file.getSize(), file.getContentType()));
            } else {
                payload.put(name, argument);
            }
        }
        if (payload.isEmpty()) {
            return null;
        }
        return OperationLogSanitizer.summarizeBody(payload, objectMapper);
    }

    /** 构建 SpEL 求值上下文：参数以变量名暴露，返回值解包后暴露为 #result。 */
    private StandardEvaluationContext buildEvaluationContext(Method method, Object[] arguments, Object result) {
        StandardEvaluationContext context = new StandardEvaluationContext();
        String[] parameterNames = parameterNameDiscoverer.getParameterNames(method);
        if (arguments != null) {
            for (int index = 0; index < arguments.length; index++) {
                Object argument = arguments[index];
                if (argument == null) {
                    continue;
                }
                String name = parameterNames != null && index < parameterNames.length
                        ? parameterNames[index] : "arg" + index;
                context.setVariable(name, toSpelValue(argument));
            }
        }
        context.setVariable("result", toSpelValue(unwrapResponse(result)));
        return context;
    }

    /** 将复杂对象转为 Map，使 SpEL 能用 #request.configName 访问 record 字段；失败时保留原对象。 */
    private Object toSpelValue(Object value) {
        if (value == null || isSimpleValue(value) || value instanceof MultipartFile) {
            return value;
        }
        try {
            return objectMapper.convertValue(value, Map.class);
        } catch (Exception exception) {
            return value;
        }
    }

    /** 剥掉 ApiResponse / ResponseEntity 外壳，让 #result 直接指向业务 DTO。 */
    private Object unwrapResponse(Object value) {
        Object current = value;
        if (current instanceof ResponseEntity<?> response) {
            current = response.getBody();
        }
        if (current instanceof ApiResponse<?> apiResponse) {
            current = apiResponse.data();
        }
        return current;
    }

    /** 解析 SpEL；解析失败只记录调试日志并返回 null，不影响业务。 */
    private String resolve(String expression, StandardEvaluationContext context) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        try {
            Object value = expressionParser.parseExpression(expression).getValue(context);
            return stringify(value);
        } catch (Exception exception) {
            LOGGER.debug("操作日志 SpEL 解析失败 expression={} error={}", expression, exception.getMessage());
            return null;
        }
    }

    /** 从返回 DTO 的常见名称字段中自动提取目标名称。 */
    private String extractTargetName(Object result) {
        Object data = unwrapResponse(result);
        if (data == null) {
            return null;
        }
        Map<?, ?> map;
        try {
            map = objectMapper.convertValue(data, Map.class);
        } catch (Exception exception) {
            return null;
        }
        for (String key : NAME_KEYS) {
            Object value = map.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return OperationLogSanitizer.truncate(String.valueOf(value), 255);
            }
        }
        return null;
    }

    private String stringify(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Collection<?> collection) {
            return String.join(",", collection.stream().map(String::valueOf).toList());
        }
        if (value.getClass().isArray()) {
            return String.join(",", Arrays.stream((Object[]) value).map(String::valueOf).toList());
        }
        return String.valueOf(value);
    }

    private boolean isSimpleValue(Object value) {
        return value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                || value instanceof Enum<?> || value instanceof java.time.temporal.Temporal;
    }

    private boolean isIgnoredParameter(Object value) {
        for (Class<?> ignored : IGNORED_PARAMETER_TYPES) {
            if (ignored.isInstance(value)) {
                return true;
            }
        }
        return false;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** 请求上下文快照。 */
    private record RequestContext(String uri, String method, String ip, String traceId) {
    }
}
