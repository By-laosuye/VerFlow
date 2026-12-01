package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 构建配置中的单个受控步骤请求。
 *
 * @param stepOrder 步骤顺序
 * @param stepName 步骤名称
 * @param operationType 受控构建操作类型
 * @param arguments 工具参数数组
 * @param workingDirectory 可选相对执行目录
 * @param timeoutSeconds 可选单步骤超时秒数
 * @param remark 步骤备注
 * @author laosuye
 */
public record BuildConfigStepRequest(
        @NotNull(message = "构建步骤顺序不能为空")
        @Min(value = 1, message = "构建步骤顺序必须从1开始")
        Integer stepOrder,
        @NotBlank(message = "构建步骤名称不能为空")
        @Size(max = 128, message = "构建步骤名称不能超过128个字符")
        String stepName,
        @NotBlank(message = "构建步骤操作不能为空")
        @Size(max = 32, message = "构建步骤操作不能超过32个字符")
        String operationType,
        @NotNull(message = "构建步骤参数不能为空")
        @Size(max = 30, message = "单个构建步骤最多支持30个参数")
        List<@Size(max = 512, message = "构建步骤单个参数不能超过512个字符") String> arguments,
        @Size(max = 512, message = "构建步骤目录不能超过512个字符")
        String workingDirectory,
        @Min(value = 1, message = "单步骤超时必须大于0")
        @Max(value = 7200, message = "单步骤超时不能超过7200秒")
        Integer timeoutSeconds,
        @Size(max = 500, message = "构建步骤备注不能超过500个字符")
        String remark) {
}
