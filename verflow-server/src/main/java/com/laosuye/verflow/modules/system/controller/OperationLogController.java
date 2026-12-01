package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.system.dto.OperationLogDetailResponse;
import com.laosuye.verflow.modules.system.dto.OperationLogResponse;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 操作日志查询接口。仅提供分页列表与详情，无新增/修改/删除入口，保证审计不可篡改。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/operation-logs")
public class OperationLogController {

    @Autowired
    private OperationLogService operationLogService;

    /** 分页查询操作日志。 */
    @GetMapping
    public ApiResponse<PageResponse<OperationLogResponse>> page(
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime,
            @RequestParam(required = false) Long operatorUserId,
            @RequestParam(required = false) String operatorName,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String operationType,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(operationLogService.page(startTime, endTime, operatorUserId, operatorName,
                module, operationType, targetType, targetId, keyword, status, pageNo, pageSize));
    }

    /** 查询单条操作日志详情。 */
    @GetMapping("/{id}")
    public ApiResponse<OperationLogDetailResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(operationLogService.detail(id));
    }
}
