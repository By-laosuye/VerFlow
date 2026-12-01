package com.laosuye.verflow.modules.database.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.database.dto.DatabaseConfigRequest;
import com.laosuye.verflow.modules.database.dto.DatabaseConfigResponse;
import com.laosuye.verflow.modules.database.dto.DatabaseTypeOption;
import com.laosuye.verflow.modules.database.service.DatabaseConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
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
 * 数据库配置接口。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/database-configs")
public class DatabaseConfigController {

    /** 数据库配置服务。 */
    @Autowired
    private DatabaseConfigService databaseConfigService;

    /** 分页查询数据库配置。 */
    @GetMapping
    public ApiResponse<PageResponse<DatabaseConfigResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(databaseConfigService.page(keyword, pageNo, pageSize));
    }

    /** 查询启用配置的下拉列表。 */
    @GetMapping("/options")
    public ApiResponse<List<DatabaseConfigResponse>> options() {
        return ApiResponse.success(databaseConfigService.listEnabled());
    }

    /** 查询支持的数据库类型，供前端下拉选择。 */
    @GetMapping("/database-types")
    public ApiResponse<List<DatabaseTypeOption>> databaseTypes() {
        return ApiResponse.success(databaseConfigService.listDatabaseTypes());
    }

    /** 新增数据库配置。 */
    @PostMapping
    @OperationLog(module = "数据库管理", type = OperationType.CREATE, desc = "新增数据库配置",
            targetType = "DatabaseConfig", targetId = "#result.id", targetName = "#result.configName")
    public ApiResponse<DatabaseConfigResponse> create(@Valid @RequestBody DatabaseConfigRequest request) {
        return ApiResponse.success(databaseConfigService.create(request));
    }

    /** 修改数据库配置。 */
    @PutMapping("/{id}")
    @OperationLog(module = "数据库管理", type = OperationType.UPDATE, desc = "修改数据库配置",
            targetType = "DatabaseConfig", targetId = "#id", targetName = "#result.configName")
    public ApiResponse<DatabaseConfigResponse> update(@PathVariable Long id,
            @Valid @RequestBody DatabaseConfigRequest request) {
        return ApiResponse.success(databaseConfigService.update(id, request));
    }

    /** 逻辑删除数据库配置。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "数据库管理", type = OperationType.DELETE, desc = "删除数据库配置",
            targetType = "DatabaseConfig", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        databaseConfigService.delete(id);
        return ApiResponse.success(null);
    }

    /** 测试已保存配置的数据库连接。 */
    @PostMapping("/{id}/test")
    public ApiResponse<String> test(@PathVariable Long id) {
        return ApiResponse.success(databaseConfigService.testConnection(id));
    }

    /** 按表单参数测试连通性，保存前即可验证。 */
    @PostMapping("/test")
    public ApiResponse<String> testDraft(@Valid @RequestBody DatabaseConfigRequest request) {
        return ApiResponse.success(databaseConfigService.testConnection(request));
    }
}
