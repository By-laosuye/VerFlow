package com.laosuye.verflow.common.exception;

import com.laosuye.verflow.common.api.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 集中处理参数校验和未知异常，避免将内部堆栈直接暴露给前端。
 *
 * @author laosuye
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理业务参数和状态校验失败，避免由统一未知异常处理器返回 500。
     *
     * @param exception 业务参数异常
     * @return 统一参数错误响应
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleIllegalArgument(IllegalArgumentException exception, HttpServletRequest request) {
        LOGGER.warn("业务参数校验失败 method={} path={} message={}",
                request.getMethod(), request.getRequestURI(), exception.getMessage());
        return ApiResponse.failure(HttpStatus.BAD_REQUEST.value(), exception.getMessage());
    }

    /**
     * 处理业务状态冲突，例如重复发起执行、任务已在执行中或状态已变更。
     * 这类异常均由业务代码主动抛出来表达可读原因，按参数错误返回而不是统一的 500。
     *
     * @param exception 业务状态异常
     * @param request 当前请求
     * @return 统一业务状态错误响应
     */
    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleIllegalState(IllegalStateException exception, HttpServletRequest request) {
        LOGGER.warn("业务状态校验失败 method={} path={} message={}",
                request.getMethod(), request.getRequestURI(), exception.getMessage());
        return ApiResponse.failure(HttpStatus.BAD_REQUEST.value(), exception.getMessage());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleConstraintViolation(ConstraintViolationException exception, HttpServletRequest request) {
        LOGGER.warn("请求参数校验失败 method={} path={} message={}",
                request.getMethod(), request.getRequestURI(), exception.getMessage());
        return ApiResponse.failure(HttpStatus.BAD_REQUEST.value(), exception.getMessage());
    }

    /**
     * 将请求体 Bean Validation 失败统一转换为 400，避免前端收到内部错误。
     *
     * @param exception 请求体参数校验异常
     * @return 统一参数错误响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpServletRequest request) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElse("请求参数不合法");
        LOGGER.warn("请求体参数校验失败 method={} path={} message={}",
                request.getMethod(), request.getRequestURI(), message);
        return ApiResponse.failure(HttpStatus.BAD_REQUEST.value(), message);
    }

    /**
     * 处理上传文件超过容器或框架上限的情况,提示调整上传限制而不是返回未知错误。
     *
     * @param exception 上传大小超限异常
     * @param request 当前请求
     * @return 统一参数错误响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiResponse<Void> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException exception,
            HttpServletRequest request) {
        LOGGER.warn("上传文件超过大小上限 method={} path={}", request.getMethod(), request.getRequestURI());
        return ApiResponse.failure(HttpStatus.BAD_REQUEST.value(), "上传文件超过大小上限,请调整上传限制或改用打包产物");
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiResponse<Void> handleUnexpectedException(Exception exception, HttpServletRequest request,
            HttpServletResponse response) {
        // SSE 长连接断线时响应已提交且内容类型为 text/event-stream，无法用统一 ApiResponse 回写。
        // 若强行返回 JSON，会触发 No converter for ApiResponse with preset Content-Type 'text/event-stream'，
        // 进而 forward 到 /error 被安全链拦截，把一次正常断连放大成一串 ERROR 堆栈。这里只记日志，不再回写。
        String contentType = response.getContentType();
        boolean eventStream = contentType != null && contentType.startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        if (response.isCommitted() || eventStream) {
            LOGGER.warn("事件流或已提交响应发生异常，跳过统一错误响应 method={} path={} reason={}",
                    request.getMethod(), request.getRequestURI(), exception.getMessage());
            return null;
        }
        // 服务端保留完整堆栈，前端仅获取通用错误，避免敏感信息泄露。
        LOGGER.error("系统发生未处理异常 method={} path={}",
                request.getMethod(), request.getRequestURI(), exception);
        return ApiResponse.failure(HttpStatus.INTERNAL_SERVER_ERROR.value(), "系统繁忙，请稍后重试");
    }
}
