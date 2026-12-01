package com.laosuye.verflow.modules.build.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** 创建打包任务请求，只允许选择已有构建配置和安全分支。 @author laosuye */
public record BuildTaskCreateRequest(
        @NotNull(message = "构建配置不能为空") Long buildConfigId,
        @Pattern(regexp = "^(?!.*(?:\\.\\.|[\\s~^:?*\\[\\]\\\\]|@\\{|//))[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$",
                message = "分支名称格式非法") String branchName) { }
