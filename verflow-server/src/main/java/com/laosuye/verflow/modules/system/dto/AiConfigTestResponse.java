package com.laosuye.verflow.modules.system.dto;

/**
 * 智能配置连通性测试结果。
 * 测试失败属于可预期的配置问题，用 success=false 返回原因，不按接口异常处理，
 * 页面因此可以同时展示「连不通」和耗时，便于区分网络慢与配置错。
 *
 * @param success 是否成功取到模型回复
 * @param elapsedMs 从发起请求到返回的耗时毫秒数
 * @param model 本次测试使用的模型名称
 * @param message 结果说明，失败时为可读原因
 * @author laosuye
 */
public record AiConfigTestResponse(
        boolean success,
        long elapsedMs,
        String model,
        String message) {
}
