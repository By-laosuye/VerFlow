package com.laosuye.verflow.modules.host.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.host.dto.HostGroupRequest;
import com.laosuye.verflow.modules.host.dto.HostGroupResponse;
import com.laosuye.verflow.modules.host.service.HostGroupService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 主机分组管理接口，向主机管理页提供左侧分组数据。
 *
 * @author laosuye
 */
@RestController
@RequestMapping("/api/host-groups")
public class HostGroupController {

    /** 主机分组业务服务。 */
    @Autowired
    private HostGroupService hostGroupService;

    /** 查询主机分组及对应主机数量。 */
    @GetMapping
    public ApiResponse<List<HostGroupResponse>> list() {
        return ApiResponse.success(hostGroupService.list());
    }

    /** 新增主机分组。 */
    @PostMapping
    @OperationLog(module = "资源管理", type = OperationType.CREATE, desc = "新增主机分组",
            targetType = "HostGroup", targetId = "#result.id", targetName = "#result.groupName")
    public ApiResponse<HostGroupResponse> create(@Valid @RequestBody HostGroupRequest request) {
        return ApiResponse.success(hostGroupService.create(request));
    }

    /** 修改主机分组。 */
    @PutMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.UPDATE, desc = "修改主机分组",
            targetType = "HostGroup", targetId = "#id", targetName = "#result.groupName")
    public ApiResponse<HostGroupResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody HostGroupRequest request) {
        return ApiResponse.success(hostGroupService.update(id, request));
    }

    /** 删除主机分组。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.DELETE, desc = "删除主机分组",
            targetType = "HostGroup", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        hostGroupService.delete(id);
        return ApiResponse.success(null);
    }
}
