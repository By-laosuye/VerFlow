package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.system.dto.AiConfigRequest;
import com.laosuye.verflow.modules.system.dto.AiConfigResponse;
import com.laosuye.verflow.modules.system.dto.AiConfigTestRequest;
import com.laosuye.verflow.modules.system.dto.AiConfigTestResponse;
import com.laosuye.verflow.modules.system.service.AiConfigService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能配置接口。
 * 维护平台级大模型接入参数，供发布说明生成等所有需要智能能力的功能共用。
 * 只提供读取与保存，密钥仅单向写入，不回传明文或密文。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/global-config/ai")
public class AiConfigController {

    /** 智能配置服务。 */
    @Autowired
    private AiConfigService aiConfigService;

    /** 读取当前智能配置。 */
    @GetMapping
    public ApiResponse<AiConfigResponse> getAiConfig() {
        return ApiResponse.success(aiConfigService.getResponse());
    }

    /** 保存智能配置。 */
    @PutMapping
    @OperationLog(module = "系统配置", type = OperationType.UPDATE, desc = "保存智能配置",
            targetType = "SystemConfig")
    public ApiResponse<AiConfigResponse> saveAiConfig(@Valid @RequestBody AiConfigRequest request) {
        return ApiResponse.success(aiConfigService.save(request));
    }

    /** 用页面当前填写的内容测试接口是否可用，未填写的字段回落到已保存配置。 */
    @PostMapping("/connection-checks")
    public ApiResponse<AiConfigTestResponse> checkConnection(@Valid @RequestBody AiConfigTestRequest request) {
        return ApiResponse.success(aiConfigService.testConnection(request));
    }
}
