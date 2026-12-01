package com.laosuye.verflow.common.api;

/**
 * 前后端统一响应结构，避免各模块自行定义返回格式。
 *
 * @param code 业务状态码
 * @param message 响应说明
 * @param data 响应数据
 * @param <T> 数据类型
 * @author laosuye
 */
public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(0, "操作成功", data);
    }

    public static <T> ApiResponse<T> failure(int code, String message) {
        return new ApiResponse<>(code, message, null);
    }
}
