package com.laosuye.verflow.modules.system.service;

/**
 * 智能配置的内部模型，接口密钥已解密，只在服务端流转。
 * 该配置面向平台内所有需要调用大模型的功能，不绑定单一业务场景。
 *
 * @param enabled 是否真正可用，开关打开且地址与模型齐备时为 true
 * @param baseUrl OpenAI 兼容接口地址，已规范化
 * @param model 模型名称
 * @param apiKey 接口密钥明文，可为空
 * @author laosuye
 */
public record AiConfig(
        boolean enabled,
        String baseUrl,
        String model,
        String apiKey) {
}
