package com.laosuye.verflow.modules.delivery.dto;

import java.util.List;

/**
 * 构建步骤返回数据。
 *
 * @param id 主键
 * @param stepOrder 步骤顺序
 * @param stepName 步骤名称
 * @param operationType 受控操作类型
 * @param arguments 工具参数数组
 * @param workingDirectory 相对执行目录
 * @param timeoutSeconds 可选单步骤超时秒数
 * @param remark 步骤备注
 * @author laosuye
 */
public record BuildConfigStepResponse(
        Long id,
        Integer stepOrder,
        String stepName,
        String operationType,
        List<String> arguments,
        String workingDirectory,
        Integer timeoutSeconds,
        String remark) {
}
