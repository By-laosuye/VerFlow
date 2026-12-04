package com.laosuye.verflow.modules.deployment.dto;

/**
 * 启动脚本校验结果。
 *
 * @param valid 是否通过
 * @param message 结果说明，失败时包含错误行与原因
 * @author laosuye
 */
public record DeploymentScriptValidateResponse(boolean valid, String message) { }
