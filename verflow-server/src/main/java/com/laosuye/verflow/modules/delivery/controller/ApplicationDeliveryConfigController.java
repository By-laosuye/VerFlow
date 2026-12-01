package com.laosuye.verflow.modules.delivery.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.delivery.dto.ApplicationDeliveryConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.ApplicationDeliveryConfigResponse;
import com.laosuye.verflow.modules.delivery.service.ApplicationDeliveryConfigService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应用交付设置聚合保存接口。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/applications/{applicationId}/delivery-config")
public class ApplicationDeliveryConfigController {

    @Autowired
    private ApplicationDeliveryConfigService applicationDeliveryConfigService;

    /** 一次性保存当前应用的代码来源与构建规则。 */
    @PutMapping
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "保存应用交付配置",
            targetId = "#applicationId")
    public ApiResponse<ApplicationDeliveryConfigResponse> save(
            @PathVariable Long applicationId,
            @Valid @RequestBody ApplicationDeliveryConfigRequest request) {
        return ApiResponse.success(applicationDeliveryConfigService.save(applicationId, request));
    }
}
