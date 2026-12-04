package com.laosuye.verflow.modules.system.dto;

/**
 * 智能配置返回数据。
 * 接口密钥只回传是否已配置，不返回明文或密文，避免敏感信息进入前端缓存。
 *
 * @param switchOn 用户保存的总开关
 * @param enabled 当前是否真正可用，开关打开且地址与模型齐备时为 true
 * @param baseUrl 接口地址
 * @param model 模型名称
 * @param apiKeyConfigured 是否已保存接口密钥
 * @param secretKeyConfigured 部署环境是否已提供加密密钥
 * @param statusHint 当前配置状态说明
 * @author laosuye
 */
public record AiConfigResponse(
        boolean switchOn,
        boolean enabled,
        String baseUrl,
        String model,
        boolean apiKeyConfigured,
        boolean secretKeyConfigured,
        String statusHint) {
}
