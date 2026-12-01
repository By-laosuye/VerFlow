package com.laosuye.verflow.modules.host.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.host.dto.HostConnectionTestResponse;
import com.laosuye.verflow.modules.host.dto.HostRequest;
import com.laosuye.verflow.modules.host.dto.HostResponse;
import com.laosuye.verflow.modules.host.service.HostConnectionTestService;
import com.laosuye.verflow.modules.host.service.HostService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 目标主机管理接口。所有接口仅返回脱敏后的主机配置数据。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/hosts")
public class HostController {

    /** 主机业务服务。 */
    @Autowired
    private HostService hostService;

    /** SSH 连通性测试服务。 */
    @Autowired
    private HostConnectionTestService hostConnectionTestService;

    /** 分页查询指定分组下的主机。 */
    @GetMapping
    public ApiResponse<PageResponse<HostResponse>> pageByGroup(
            @RequestParam Long hostGroupId,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(hostService.pageByGroup(hostGroupId, pageNo, pageSize));
    }

    /** 新增主机。 */
    @PostMapping
    @OperationLog(module = "资源管理", type = OperationType.CREATE, desc = "新增主机",
            targetType = "Host", targetId = "#result.id", targetName = "#result.hostName",
            includeRequest = false)
    public ApiResponse<HostResponse> create(@Valid @RequestBody HostRequest request) {
        return ApiResponse.success(hostService.create(request));
    }

    /** 使用尚未保存的主机表单信息执行 SSH 连通性测试。 */
    @PostMapping("/connection-tests")
    public ApiResponse<HostConnectionTestResponse> connectionTestDraft(@Valid @RequestBody HostRequest request) {
        return ApiResponse.success(hostConnectionTestService.testDraft(request));
    }

    /** 修改主机。 */
    @PutMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.UPDATE, desc = "修改主机",
            targetType = "Host", targetId = "#id", targetName = "#result.hostName",
            includeRequest = false)
    public ApiResponse<HostResponse> update(@PathVariable Long id, @Valid @RequestBody HostRequest request) {
        return ApiResponse.success(hostService.update(id, request));
    }

    /** 逻辑删除主机。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.DELETE, desc = "删除主机",
            targetType = "Host", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        hostService.delete(id);
        return ApiResponse.success(null);
    }

    /** 使用已保存的主机登录信息执行 SSH 连通性测试。 */
    @PostMapping("/{id}/connection-tests")
    public ApiResponse<HostConnectionTestResponse> connectionTest(@PathVariable Long id) {
        return ApiResponse.success(hostConnectionTestService.test(id));
    }
}
