package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.Size;

/**
 * 智能配置连通性测试请求。
 * 允许先用页面上尚未保存的内容发起测试，字段留空时回落到已保存的配置；
 * 接口密钥留空表示沿用已保存的密钥，避免为了测试必须先落库。
 *
 * @param baseUrl 待测试的接口地址，留空使用已保存配置
 * @param model 待测试的模型名称，留空使用已保存配置
 * @param apiKey 待测试的接口密钥明文，留空使用已保存的密钥
 * @author laosuye
 */
public record AiConfigTestRequest(
        @Size(max = 512, message = "接口地址不能超过512个字符")
        String baseUrl,
        @Size(max = 128, message = "模型名称不能超过128个字符")
        String model,
        @Size(max = 512, message = "接口密钥不能超过512个字符")
        String apiKey) {
}
