package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 智能配置保存请求。
 * 接口密钥单独传输，为空表示不修改已保存的密钥；需要删除时显式传 clearApiKey。
 *
 * @param enabled 是否启用智能生成
 * @param baseUrl OpenAI 兼容接口地址，形如 http://10.0.0.8:11434/v1
 * @param model 模型名称
 * @param apiKey 接口密钥明文，仅保存时传输，不回显
 * @param clearApiKey 是否清除已保存的接口密钥
 * @author laosuye
 */
public record AiConfigRequest(
        @NotNull(message = "请选择是否启用智能配置")
        Boolean enabled,
        @Size(max = 512, message = "接口地址不能超过512个字符")
        String baseUrl,
        @Size(max = 128, message = "模型名称不能超过128个字符")
        String model,
        @Size(max = 512, message = "接口密钥不能超过512个字符")
        String apiKey,
        Boolean clearApiKey) {
}
