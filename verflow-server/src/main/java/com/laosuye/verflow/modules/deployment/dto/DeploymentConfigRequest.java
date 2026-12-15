package com.laosuye.verflow.modules.deployment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** 应用发布配置新增或修改请求。 @author laosuye */
public record DeploymentConfigRequest(
        @NotBlank(message = "发布配置名称不能为空") @Size(max = 128, message = "发布配置名称不能超过128个字符") String configName,
        @NotNull(message = "应用不能为空") Long applicationId,
        @NotNull(message = "环境不能为空") Long environmentId,
        @NotNull(message = "发布主机组不能为空") Long hostGroupId,
        /** 关联数据库配置主键，仅 JAR/WAR 支持，ZIP 传空。 */
        Long databaseConfigId,
        @NotEmpty(message = "至少选择一台发布主机") @Size(max = 20, message = "单个发布配置最多选择20台主机") List<Long> hostIds,
        @NotBlank(message = "发布方式不能为空") @Pattern(regexp = "^(SERIAL|PARALLEL)$", message = "发布方式仅支持SERIAL或PARALLEL") String deploymentMode,
        @NotNull(message = "最大并行数不能为空") @Min(value = 1, message = "最大并行数必须大于0") @Max(value = 20, message = "最大并行数不能超过20") Integer maxParallelism,
        /** 是否需要备份：1-备份当前版本（默认），0-不备份并清理历史备份与临时目录。 */
        @Min(value = 0, message = "备份开关只能为0或1") @Max(value = 1, message = "备份开关只能为0或1") Integer backupEnabled,
        @NotNull(message = "状态不能为空") @Min(value = 0, message = "状态只能为0或1") @Max(value = 1, message = "状态只能为0或1") Integer status,
        @Size(max = 500, message = "备注不能超过500个字符") String remark,
        /** 启动脚本维护方式：0-手工维护（默认），1-平台生成并在每次发布时覆盖。 */
        @Min(value = 0, message = "脚本维护方式只能为0或1") @Max(value = 1, message = "脚本维护方式只能为0或1") Integer scriptMode,
        /** 平台生成脚本的参数，仅 scriptMode=1 时必填。 */
        @Valid DeploymentScriptConfig scriptConfig,
        /**
         * 用户在页面上编辑后的启动脚本内容。
         * 为空表示由平台按 scriptConfig 渲染；非空时直接落库并随快照发布，不再重新渲染。
         */
        @Size(max = 20000, message = "启动脚本内容不能超过20000个字符") String startScriptContent,
        @Size(max = 20, message = "发布参数不能超过20项") List<@Valid DeploymentConfigVariableRequest> variables) { }
